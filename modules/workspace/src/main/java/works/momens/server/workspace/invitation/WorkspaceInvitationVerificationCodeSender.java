package works.momens.server.workspace.invitation;

/**
 * 워크스페이스 초대 수락에 필요한 인증번호를 발송하는 공개 API입니다.
 *
 * <p>로그인한 계정의 이메일과 초대받은 이메일이 다른 사용자도 초대를 수락할 수 있도록 합니다. 인증번호는 초대에 등록된 이메일로만 발송하며, 호출자가 수신 주소를 지정할 수
 * 없습니다.
 */
public interface WorkspaceInvitationVerificationCodeSender {

  SentVerificationCode send(SendInvitationVerificationCodeCommand command);
}
