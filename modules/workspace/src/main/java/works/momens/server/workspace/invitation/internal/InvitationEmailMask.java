package works.momens.server.workspace.invitation.internal;

/**
 * 초대받은 이메일의 일부를 마스킹합니다.
 *
 * <p>초대 링크를 통해 전체 이메일 주소가 노출되지 않도록 하면서도, 사용자가 인증번호를 수신할 이메일을 식별할 수 있도록 합니다.
 */
final class InvitationEmailMask {

  private static final String MASK = "•••";

  private InvitationEmailMask() {}

  /** 이메일 아이디가 한 글자인 경우에도 전체 이메일 주소가 노출되지 않도록 아이디 전체를 마스킹합니다. */
  static String mask(String email) {
    int at = email.lastIndexOf('@');
    return (at > 1 ? email.substring(0, 1) : "") + MASK + email.substring(at);
  }
}
