package works.momens.server.workspace.membership.internal;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;
import works.momens.server.workspace.membership.AddMembershipByEmailCommand;
import works.momens.server.workspace.membership.AddMembershipCommand;
import works.momens.server.workspace.membership.ChangeMembershipRoleCommand;
import works.momens.server.workspace.membership.LeaveWorkspaceCommand;
import works.momens.server.workspace.membership.MembershipErrorCode;
import works.momens.server.workspace.membership.PendingInvitationRevoker;
import works.momens.server.workspace.membership.RemoveMembershipCommand;
import works.momens.server.workspace.membership.TransferOwnershipCommand;
import works.momens.server.workspace.membership.UserWorkspaceMembership;
import works.momens.server.workspace.membership.WorkspaceMembershipDetail;
import works.momens.server.workspace.membership.WorkspaceMembershipWriter;
import works.momens.server.workspace.membership.WorkspaceRole;

/** owner 보호와 자기 제거 금지를 검증하고 소유권을 이전합니다. 멤버 추가는 단일 INSERT와 복합 PK로 동시 요청의 중복을 방지합니다. */
@Service
@RequiredArgsConstructor
class WorkspaceMembershipWriterImpl implements WorkspaceMembershipWriter {

  private final WorkspaceMemberRepository workspaceMemberRepository;
  private final UserService userService;
  private final PendingInvitationRevoker pendingInvitationRevoker;
  private final Clock clock = Clock.systemUTC();

  @Override
  @Transactional
  public void addByEmail(AddMembershipByEmailCommand command) {
    UserProfile invitee =
        userService
            .findByEmail(command.email())
            .orElseThrow(() ->
                new BusinessException(
                    MembershipErrorCode.WORKSPACE_INVITEE_NOT_FOUND,
                    Map.of("email", String.valueOf(command.email()))));
    Optional<WorkspaceMember> existing =
        workspaceMemberRepository.findByWorkspaceIdAndUserId(command.workspaceId(), invitee.id());
    if (existing.isPresent()) {
      if (existing.get().getRole().equals(command.role().value())) {
        return;
      }
      throw new BusinessException(
          MembershipErrorCode.WORKSPACE_MEMBER_ROLE_CONFLICT,
          Map.of("user_id", invitee.id().toString()));
    }
    userService.preventDeletion(invitee.id());
    workspaceMemberRepository.insertIfAbsent(
        command.workspaceId(), invitee.id(), command.role().value(), clock.instant());
  }

  @Override
  @Transactional
  public Optional<WorkspaceMembershipDetail> addIfAbsent(AddMembershipCommand command) {
    userService.preventDeletion(command.userId());
    int inserted =
        workspaceMemberRepository.insertIfAbsent(
            command.workspaceId(), command.userId(), command.role().value(), clock.instant());
    if (inserted == 0) {
      return Optional.empty();
    }
    return workspaceMemberRepository
        .findByWorkspaceIdAndUserId(command.workspaceId(), command.userId())
        .map(member ->
            new WorkspaceMembershipDetail(
                member.getUserId(),
                member.getRole(),
                member.getCreatedAt(),
                member.getUpdatedAt()));
  }

  @Override
  @Transactional
  public void changeRole(ChangeMembershipRoleCommand command) {
    int changed =
        workspaceMemberRepository.changeRoleUnlessOwner(
            command.workspaceId(), command.targetUserId(), command.role().value(), clock.instant());
    if (changed == 0) {
      throw rejection(
          command.workspaceId(),
          command.targetUserId(),
          MembershipErrorCode.WORKSPACE_OWNER_PROTECTED);
    }
  }

  @Override
  @Transactional
  public void transferOwnership(TransferOwnershipCommand command) {
    UUID workspaceId = command.workspaceId();
    if (command.ownerUserId().equals(command.targetUserId())) {
      throw rejection(
          workspaceId,
          command.targetUserId(),
          MembershipErrorCode.WORKSPACE_OWNERSHIP_TARGET_NOT_ADMIN);
    }
    Instant now = clock.instant();
    int demoted =
        workspaceMemberRepository.replaceRole(
            workspaceId,
            command.ownerUserId(),
            WorkspaceRole.OWNER.value(),
            WorkspaceRole.ADMIN.value(),
            now);
    if (demoted == 0) {
      throw ownerRequired(workspaceId);
    }
    int promoted =
        workspaceMemberRepository.replaceRole(
            workspaceId,
            command.targetUserId(),
            WorkspaceRole.ADMIN.value(),
            WorkspaceRole.OWNER.value(),
            now);
    if (promoted == 0) {
      throw rejection(
          workspaceId,
          command.targetUserId(),
          MembershipErrorCode.WORKSPACE_OWNERSHIP_TARGET_NOT_ADMIN);
    }
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void lockOwner(UUID workspaceId, UUID ownerUserId) {
    if (workspaceMemberRepository.lockOwner(workspaceId, ownerUserId).isEmpty()) {
      throw ownerRequired(workspaceId);
    }
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public List<UserWorkspaceMembership> lockUserMemberships(UUID userId) {
    return workspaceMemberRepository.findByUserIdOrderByWorkspaceIdAsc(userId).stream()
        .map(member -> new UserWorkspaceMembership(member.getWorkspaceId(), member.getRole()))
        .toList();
  }

  @Override
  @Transactional
  public void remove(RemoveMembershipCommand command) {
    if (command.userId().equals(command.targetUserId())) {
      throw new BusinessException(
          MembershipErrorCode.WORKSPACE_SELF_REMOVAL_NOT_ALLOWED,
          Map.of("user_id", command.targetUserId().toString()));
    }
    int deleted = endMembership(command.workspaceId(), command.targetUserId(), command.userId());
    if (deleted == 0) {
      throw rejection(
          command.workspaceId(),
          command.targetUserId(),
          MembershipErrorCode.WORKSPACE_OWNER_PROTECTED);
    }
  }

  @Override
  @Transactional
  public void leave(LeaveWorkspaceCommand command) {
    int deleted = endMembership(command.workspaceId(), command.userId(), command.userId());
    if (deleted == 0) {
      throw rejection(
          command.workspaceId(),
          command.userId(),
          MembershipErrorCode.WORKSPACE_OWNER_CANNOT_LEAVE);
    }
  }

  /**
   * 대기 중인 초대를 폐기한 뒤 owner가 아닌 멤버십을 삭제하고 삭제된 행 수를 반환합니다. 0이면 호출자가 예외를 던져 초대 폐기도 되돌려야 합니다.
   *
   * <p>초대 수락은 초대 행을 잠근 뒤 멤버십을 추가하므로, 멤버십을 먼저 삭제하면 서로를 기다릴 수 있습니다.
   */
  private int endMembership(UUID workspaceId, UUID targetUserId, UUID requesterId) {
    pendingInvitationRevoker.revokePending(workspaceId, targetUserId, requesterId);
    return workspaceMemberRepository.deleteUnlessOwner(workspaceId, targetUserId);
  }

  /** 대상에 대한 변경을 거부하는 예외를 만듭니다. 대상이 멤버이면 {@code codeForMember}를, 아니면 멤버가 없다는 코드를 사용합니다. */
  private BusinessException rejection(
      UUID workspaceId, UUID targetUserId, MembershipErrorCode codeForMember) {
    if (workspaceMemberRepository.findByWorkspaceIdAndUserId(workspaceId, targetUserId).isEmpty()) {
      return new BusinessException(
          MembershipErrorCode.WORKSPACE_MEMBER_NOT_FOUND,
          Map.of("workspace_id", workspaceId.toString(), "user_id", targetUserId.toString()));
    }
    return new BusinessException(codeForMember, Map.of("user_id", targetUserId.toString()));
  }

  private static BusinessException ownerRequired(UUID workspaceId) {
    return new BusinessException(
        CommonErrorCode.AUTH_FORBIDDEN,
        Map.of(
            "workspace_id", workspaceId.toString(), "required_role", WorkspaceRole.OWNER.value()));
  }
}
