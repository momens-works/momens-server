package works.momens.server.workspace.invitation.internal;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import works.momens.server.common.api.BusinessException;
import works.momens.server.user.UserService;
import works.momens.server.workspace.core.WorkspaceDetail;
import works.momens.server.workspace.core.WorkspaceErrorCode;
import works.momens.server.workspace.core.WorkspaceReader;
import works.momens.server.workspace.invitation.InvitationErrorCode;
import works.momens.server.workspace.membership.MembershipErrorCode;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;

/**
 * 초대 수락과 인증번호 발송에 공통으로 적용하는 초대 검증을 담당합니다. 초대 링크를 기준으로 로그인한 사용자가 해당 초대를 수락할 수 있는지 확인합니다.
 *
 * <p>같은 토큰으로 동시에 들어온 요청이 모두 검증을 통과하지 않도록 초대 행에 lock을 걸고 조회합니다. 여러 검증에 동시에 걸리는 요청은 먼저 검사한 조건의
 * status로 응답하므로, 검증 순서를 바꾸면 같은 요청의 응답 status가 달라집니다.
 */
@RequiredArgsConstructor
class AcceptableInvitationFinder {

  private final WorkspaceInvitationRepository repository;
  private final WorkspaceMembershipReader membershipReader;
  private final WorkspaceReader workspaceReader;
  private final UserService userService;

  /** 초대 검증 이후에도 사용자와 초대의 상태가 변경되지 않도록, 후속 처리가 완료될 때까지 잠금이 유지되는 트랜잭션 내에서 호출해야 합니다. */
  WorkspaceInvitation findForUpdate(UUID userId, String rawToken, Instant now) {
    if (rawToken.isEmpty()) {
      throw new BusinessException(InvitationErrorCode.INVITATION_INVALID_TOKEN, Map.of());
    }

    // 탈퇴도 사용자를 잠근 뒤 초대를 폐기하므로, 서로 기다리지 않도록 같은 순서로 잠급니다.
    userService.preventDeletion(userId);
    WorkspaceInvitation invitation =
        repository
            .findByTokenHash(InvitationToken.hash(rawToken))
            .orElseThrow(
                () -> new BusinessException(InvitationErrorCode.INVITATION_NOT_FOUND, Map.of()));

    UUID workspaceId = invitation.getWorkspaceId();
    if (membershipReader.roleOf(workspaceId, userId).isPresent()) {
      throw alreadyMember(userId, requireWorkspace(workspaceId));
    }
    return switch (invitation.effectiveStatus(now)) {
      case PENDING -> invitation;
      case ACCEPTED ->
          throw new BusinessException(InvitationErrorCode.INVITATION_ALREADY_ACCEPTED, Map.of());
      case REVOKED -> throw new BusinessException(InvitationErrorCode.INVITATION_REVOKED, Map.of());
      case EXPIRED -> throw new BusinessException(InvitationErrorCode.INVITATION_EXPIRED, Map.of());
    };
  }

  WorkspaceDetail requireWorkspace(UUID workspaceId) {
    return workspaceReader
        .findById(workspaceId)
        .orElseThrow(() ->
            new BusinessException(
                WorkspaceErrorCode.WORKSPACE_NOT_FOUND,
                Map.of("workspace_id", workspaceId.toString())));
  }

  static BusinessException alreadyMember(UUID userId, WorkspaceDetail workspace) {
    return new BusinessException(
        MembershipErrorCode.WORKSPACE_MEMBER_ALREADY_EXISTS,
        Map.of("user_id", userId.toString(), "slug", workspace.slug()));
  }
}
