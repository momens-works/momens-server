package works.momens.server.workspace.invitation;

import lombok.RequiredArgsConstructor;
import works.momens.server.common.api.ErrorCode;

@RequiredArgsConstructor
public enum InvitationErrorCode implements ErrorCode {
  INVITATION_INVALID_EMAIL(400, "초대할 이메일 형식이 올바르지 않습니다."),
  INVITATION_INVALID_TOKEN(400, "초대 토큰이 유효하지 않습니다."),
  INVITATION_VERIFICATION_CODE_INVALID(400, "인증번호가 일치하지 않습니다."),
  INVITATION_EMAIL_MISMATCH(403, "초대받은 이메일과 로그인한 계정의 이메일이 일치하지 않습니다."),
  INVITATION_NOT_FOUND(404, "초대를 찾을 수 없습니다."),
  INVITATION_ALREADY_ACCEPTED(409, "이미 수락된 초대입니다."),
  INVITATION_ALREADY_PENDING(409, "같은 이메일로 보낸 대기 중인 초대가 이미 있습니다."),
  INVITATION_EXPIRED(409, "만료된 초대입니다."),
  INVITATION_REVOKED(409, "폐기된 초대입니다."),
  INVITATION_VERIFICATION_CODE_EXPIRED(409, "유효한 인증번호가 없습니다. 인증번호를 다시 요청해 주세요."),
  INVITATION_VERIFICATION_ATTEMPTS_EXCEEDED(429, "인증번호 입력 횟수를 초과했습니다."),
  INVITATION_VERIFICATION_RESEND_TOO_SOON(429, "아직 인증번호를 다시 발송할 수 없습니다."),
  INVITATION_VERIFICATION_SEND_LIMIT_EXCEEDED(429, "인증번호 발송 횟수를 초과했습니다."),
  INVITATION_EMAIL_SEND_FAILED(502, "초대 이메일을 발송하지 못했습니다."),
  INVITATION_VERIFICATION_EMAIL_SEND_FAILED(502, "인증번호를 발송하지 못했습니다. 다시 시도해 주세요.");

  private final int status;
  private final String defaultMessage;

  @Override
  public String code() {
    return name();
  }

  @Override
  public int status() {
    return status;
  }

  @Override
  public String defaultMessage() {
    return defaultMessage;
  }
}
