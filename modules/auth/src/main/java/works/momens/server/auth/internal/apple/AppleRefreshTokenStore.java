package works.momens.server.auth.internal.apple;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.encrypt.AesGcmBytesEncryptor;
import org.springframework.security.crypto.encrypt.BytesEncryptor;
import org.springframework.stereotype.Repository;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.internal.config.AppleProperties;
import works.momens.server.common.api.BusinessException;

/**
 * 회원 탈퇴 시 Apple 계정과의 연결을 해제하는 데 필요한 refresh token을 관리합니다.
 *
 * <p>사용자별로 하나의 Apple refresh token만 유지하며, 재로그인 시 새로 발급받은 토큰으로 교체합니다. 동일한 사용자의 로그인 요청이 동시에 들어오더라도
 * 토큰이 중복 저장되지 않아야 합니다.
 *
 * <p>회원 탈퇴로 사용자 데이터가 삭제된 이후에도 Apple 토큰 폐기를 재시도할 수 있도록, 폐기가 완료될 때까지 저장된 refresh token을 유지해야 합니다.
 */
@Repository
public class AppleRefreshTokenStore {

  private static final int KEY_BYTES = 32;
  private static final String UPSERT =
      """
      INSERT INTO apple_refresh_tokens (user_id, refresh_token_enc)
      VALUES (:userId, :refreshTokenEnc)
      ON CONFLICT (user_id)
      DO UPDATE SET
          refresh_token_enc = EXCLUDED.refresh_token_enc,
          updated_at = NOW()
      """;

  private final JdbcClient jdbcClient;
  private final BytesEncryptor encryptor;

  AppleRefreshTokenStore(JdbcClient jdbcClient, AppleProperties properties) {
    this.jdbcClient = jdbcClient;
    this.encryptor = properties.isConfigured() ? encryptor(properties.tokenKey()) : null;
  }

  public void save(UUID userId, String refreshToken) {
    if (encryptor == null) {
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_UNCONFIGURED);
    }
    jdbcClient
        .sql(UPSERT)
        .param("userId", userId)
        .param("refreshTokenEnc", encryptor.encrypt(refreshToken.getBytes(StandardCharsets.UTF_8)))
        .update();
  }

  private static BytesEncryptor encryptor(String base64Key) {
    byte[] key = Base64.getDecoder().decode(base64Key);
    if (key.length != KEY_BYTES) {
      throw new IllegalArgumentException("Apple token key must decode to 32 bytes");
    }
    return AesGcmBytesEncryptor.withSecretKey(new SecretKeySpec(key, "AES")).build();
  }
}
