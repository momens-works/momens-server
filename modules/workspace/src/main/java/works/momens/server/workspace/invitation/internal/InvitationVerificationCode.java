package works.momens.server.workspace.invitation.internal;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 워크스페이스 초대 수락에 필요한 인증번호를 생성하고 안전하게 검증할 수 있도록 합니다.
 *
 * <p>6자리 인증번호는 가능한 값의 범위가 작아 일반 해시만으로는 전수 대입을 통한 원문 추측을 방지하기 어렵습니다. DB에 저장된 정보만으로 인증번호를 알아낼 수 없도록
 * DB에 저장하지 않는 초대 토큰 원문을 키로 사용하여 HMAC을 계산합니다.
 */
final class InvitationVerificationCode {

  private static final int CODE_BOUND = 1_000_000;
  private static final String HMAC_ALGORITHM = "HmacSHA256";
  private static final SecureRandom RANDOM = new SecureRandom();

  private InvitationVerificationCode() {}

  static String generate() {
    return String.format(Locale.ROOT, "%06d", RANDOM.nextInt(CODE_BOUND));
  }

  static String hash(String rawToken, String code) {
    try {
      Mac mac = Mac.getInstance(HMAC_ALGORITHM);
      mac.init(new SecretKeySpec(rawToken.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
      return HexFormat.of().formatHex(mac.doFinal(code.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }
}
