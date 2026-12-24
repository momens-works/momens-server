package works.momens.server.workspace.invitation;

/**
 * 워크스페이스 초대 생성, 재발송, 폐기를 담당하는 public API입니다.
 *
 * <p>초대 생성과 재발송에는 이메일 발송이 포함됩니다. 이메일 발송에 실패하면 초대 행은 유지되고 현재 링크의 발송 시각만 비어 있는 상태로 남으며, 호출한 쪽에는 502를
 * 반환합니다.
 *
 * <p>초대 수락은 {@link WorkspaceInvitationAcceptor}로 분리합니다. 이 API의 생성, 재발송, 폐기는 워크스페이스 관리자만 호출할 수 있지만,
 * 초대 수락은 로그인한 사용자라면 누구나 호출할 수 있어 호출 화면과 권한 조건이 서로 다릅니다.
 */
public interface WorkspaceInvitationWriter {

  WorkspaceInvitationDetail create(CreateInvitationCommand command);

  WorkspaceInvitationDetail resend(ResendInvitationCommand command);

  WorkspaceInvitationDetail revoke(RevokeInvitationCommand command);

  /**
   * 사용자의 이메일로 보낸 대기 중인 초대를 모두 폐기합니다. 멤버십이 끝나는 사용자가 그 전에 받은 초대로 다시 들어오지 못하게 할 때 사용합니다.
   *
   * <p>호출자의 트랜잭션에 참여합니다. 사용자가 없으면 아무것도 하지 않습니다.
   */
  void revokePendingForInvitee(RevokeInviteeInvitationsCommand command);
}
