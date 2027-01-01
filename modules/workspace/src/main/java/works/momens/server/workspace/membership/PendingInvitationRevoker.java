package works.momens.server.workspace.membership;

import java.util.UUID;

/**
 * 멤버십이 끝나거나 탈퇴하는 사용자에게 보낸 대기 중인 초대를 폐기합니다. 그 전에 받은 초대로 다시 들어오지 못하게 합니다.
 *
 * <p>{@code membership}은 {@code invitation}을 참조할 수 없으므로 인터페이스를 여기에 두고 {@code invitation}이 구현합니다.
 */
public interface PendingInvitationRevoker {

  /** 호출자의 트랜잭션에 참여합니다. 사용자가 없으면 아무것도 하지 않습니다. */
  void revokePending(UUID workspaceId, UUID inviteeUserId, UUID revokerUserId);

  /** 아직 멤버가 아닌 워크스페이스에서 받은 초대까지 모두 폐기합니다. 호출자의 트랜잭션에 참여합니다. */
  void revokeAllPending(UUID inviteeUserId);
}
