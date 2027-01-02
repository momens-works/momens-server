package works.momens.server.workspace.invitation;

import java.util.UUID;

/** 인증번호는 로그인한 계정의 이메일과 초대받은 이메일이 일치하지 않는 경우에만 검증합니다. */
public record AcceptInvitationCommand(UUID userId, String rawToken, String verificationCode) {

  public AcceptInvitationCommand {
    rawToken = rawToken == null ? "" : rawToken.trim();
    verificationCode = verificationCode == null ? "" : verificationCode.trim();
  }
}
