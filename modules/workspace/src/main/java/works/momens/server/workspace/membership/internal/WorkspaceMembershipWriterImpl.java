package works.momens.server.workspace.membership.internal;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;
import works.momens.server.workspace.membership.AddMembershipByEmailCommand;
import works.momens.server.workspace.membership.AddMembershipCommand;
import works.momens.server.workspace.membership.ChangeMembershipRoleCommand;
import works.momens.server.workspace.membership.MembershipErrorCode;
import works.momens.server.workspace.membership.RemoveMembershipCommand;
import works.momens.server.workspace.membership.TransferOwnershipCommand;
import works.momens.server.workspace.membership.WorkspaceMembershipDetail;
import works.momens.server.workspace.membership.WorkspaceMembershipWriter;
import works.momens.server.workspace.membership.WorkspaceRole;

/** owner 보호와 자기 제거 금지를 검증하고 소유권을 이전합니다. 멤버 추가는 단일 INSERT와 복합 PK로 동시 요청의 중복을 방지합니다. */
@Service
@RequiredArgsConstructor
class WorkspaceMembershipWriterImpl implements WorkspaceMembershipWriter {

  private final WorkspaceMemberRepository workspaceMemberRepository;
  private final UserService userService;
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
    workspaceMemberRepository.insertIfAbsent(
        command.workspaceId(), invitee.id(), command.role().value(), clock.instant());
  }

  @Override
  @Transactional
  public Optional<WorkspaceMembershipDetail> addIfAbsent(AddMembershipCommand command) {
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
      throw ownerProtectedOrNotFound(command.workspaceId(), command.targetUserId());
    }
  }

  @Override
  @Transactional
  public void transferOwnership(TransferOwnershipCommand command) {
    UUID workspaceId = command.workspaceId();
    Instant now = clock.instant();
    int demoted =
        workspaceMemberRepository.replaceRole(
            workspaceId,
            command.ownerUserId(),
            WorkspaceRole.OWNER.value(),
            WorkspaceRole.ADMIN.value(),
            now);
    if (demoted == 0) {
      throw new BusinessException(
          CommonErrorCode.AUTH_FORBIDDEN,
          Map.of(
              "workspace_id",
              workspaceId.toString(),
              "required_role",
              WorkspaceRole.OWNER.value()));
    }
    // 위에서 owner를 admin으로 바꿨으므로, 대상이 자기 자신이면 아래 조건을 통과해 다시 owner가 됩니다.
    if (command.ownerUserId().equals(command.targetUserId())) {
      throw targetNotAdmin(command.targetUserId());
    }
    int promoted =
        workspaceMemberRepository.replaceRole(
            workspaceId,
            command.targetUserId(),
            WorkspaceRole.ADMIN.value(),
            WorkspaceRole.OWNER.value(),
            now);
    if (promoted == 0) {
      requireMember(workspaceId, command.targetUserId());
      throw targetNotAdmin(command.targetUserId());
    }
  }

  @Override
  @Transactional
  public void remove(RemoveMembershipCommand command) {
    if (command.userId().equals(command.targetUserId())) {
      throw new BusinessException(
          MembershipErrorCode.WORKSPACE_SELF_REMOVAL_NOT_ALLOWED,
          Map.of("user_id", command.targetUserId().toString()));
    }
    int deleted =
        workspaceMemberRepository.deleteUnlessOwner(command.workspaceId(), command.targetUserId());
    if (deleted == 0) {
      throw ownerProtectedOrNotFound(command.workspaceId(), command.targetUserId());
    }
  }

  private WorkspaceMember requireMember(UUID workspaceId, UUID userId) {
    return workspaceMemberRepository
        .findByWorkspaceIdAndUserId(workspaceId, userId)
        .orElseThrow(() ->
            new BusinessException(
                MembershipErrorCode.WORKSPACE_MEMBER_NOT_FOUND,
                Map.of("workspace_id", workspaceId.toString(), "user_id", userId.toString())));
  }

  /** owner를 제외한 변경이 0행일 때의 원인을 구분합니다. 멤버가 있으면 owner이고, 없으면 멤버가 아닙니다. */
  private BusinessException ownerProtectedOrNotFound(UUID workspaceId, UUID userId) {
    requireMember(workspaceId, userId);
    return new BusinessException(
        MembershipErrorCode.WORKSPACE_OWNER_PROTECTED, Map.of("user_id", userId.toString()));
  }

  private static BusinessException targetNotAdmin(UUID userId) {
    return new BusinessException(
        MembershipErrorCode.WORKSPACE_OWNERSHIP_TARGET_NOT_ADMIN,
        Map.of("user_id", userId.toString()));
  }
}
