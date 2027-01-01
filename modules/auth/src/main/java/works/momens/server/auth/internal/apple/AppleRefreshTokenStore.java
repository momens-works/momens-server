package works.momens.server.auth.internal.apple;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.encrypt.AesGcmBytesEncryptor;
import org.springframework.security.crypto.encrypt.BytesEncryptor;
import org.springframework.stereotype.Repository;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.internal.config.AppleClientRegistration;
import works.momens.server.auth.internal.config.AppleProperties;
import works.momens.server.common.api.BusinessException;

/**
 * 회원 탈퇴 시 Apple 계정과의 연결을 해제하는 데 필요한 refresh token을 관리합니다. 동일한 사용자가 여러 클라이언트에서 로그인하더라도 각 클라이언트에서
 * 발급받은 최신 토큰을 독립적으로 유지합니다.
 *
 * <p>동일한 사용자의 로그인 요청이 동시에 들어오더라도 refresh token이 중복 저장되지 않도록 단일 UPSERT 문으로 처리합니다. JPA에서 UPSERT를 직접
 * 지원하지 않으므로 SQL을 사용합니다. 토큰을 교체해도 폐기 표시는 유지합니다.
 *
 * <p>회원 탈퇴로 사용자 데이터가 삭제된 이후에도 Apple 토큰 폐기를 재시도할 수 있어야 합니다. 따라서 {@code users} 테이블을 참조하는 외래 키를 설정하지
 * 않으며, 토큰 폐기가 완료되거나 재시도를 포기하거나 Apple 계정의 연결 해제 또는 삭제 알림을 수신할 때까지 refresh token을 보관합니다.
 */
@Repository
public class AppleRefreshTokenStore {

  private static final int KEY_BYTES = 32;
  private static final String UPSERT =
      """
      INSERT INTO apple_refresh_tokens (user_id, client_id, refresh_token_enc)
      VALUES (:userId, :clientId, :refreshTokenEnc)
      ON CONFLICT (user_id, client_id)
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

  public void save(UUID userId, AppleClientRegistration client, String refreshToken) {
    if (encryptor == null) {
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_UNCONFIGURED);
    }
    jdbcClient
        .sql(UPSERT)
        .param("userId", userId)
        .param("clientId", client.clientId())
        .param("refreshTokenEnc", encryptor.encrypt(refreshToken.getBytes(StandardCharsets.UTF_8)))
        .update();
  }

  /** 지정한 시각까지 저장된 Apple refresh token만 삭제합니다. 알림 수신이 지연되더라도 알림 발생 이후 다시 로그인하여 저장한 토큰은 유지합니다. */
  public void deleteSavedUntil(UUID userId, Instant savedUntil) {
    jdbcClient
        .sql(
            "DELETE FROM apple_refresh_tokens"
                + " WHERE user_id = :userId AND updated_at <= :savedUntil")
        .param("userId", userId)
        .param("savedUntil", Timestamp.from(savedUntil))
        .update();
  }

  public void requestRevocation(UUID userId, Instant requestedAt) {
    jdbcClient
        .sql(
            "UPDATE apple_refresh_tokens"
                + " SET revocation_requested_at = :requestedAt, next_revocation_at = :requestedAt"
                + " WHERE user_id = :userId")
        .param("userId", userId)
        .param("requestedAt", Timestamp.from(requestedAt))
        .update();
  }

  public List<PendingRevocation> findDueRevocations(Instant now, int limit) {
    return jdbcClient
        .sql(
            "SELECT user_id, client_id, refresh_token_enc, revocation_requested_at"
                + " FROM apple_refresh_tokens"
                + " WHERE next_revocation_at <= :now ORDER BY next_revocation_at LIMIT :limit")
        .param("now", Timestamp.from(now))
        .param("limit", limit)
        .query((rs, rowNum) ->
            new PendingRevocation(
                rs.getObject("user_id", UUID.class),
                rs.getString("client_id"),
                rs.getBytes("refresh_token_enc"),
                rs.getTimestamp("revocation_requested_at").toInstant()))
        .list();
  }

  public String decrypt(PendingRevocation pending) {
    return new String(encryptor.decrypt(pending.refreshTokenEnc()), StandardCharsets.UTF_8);
  }

  /** 조회한 뒤 교체된 토큰의 폐기는 미루지 않습니다. */
  public void postponeRevocation(PendingRevocation pending, Instant nextAttemptAt) {
    jdbcClient
        .sql(
            "UPDATE apple_refresh_tokens SET next_revocation_at = :nextAttemptAt"
                + " WHERE user_id = :userId AND refresh_token_enc = :refreshTokenEnc")
        .param("userId", pending.userId())
        .param("refreshTokenEnc", pending.refreshTokenEnc())
        .param("nextAttemptAt", Timestamp.from(nextAttemptAt))
        .update();
  }

  /** 조회한 뒤 교체된 토큰은 아직 폐기하지 않았으므로 남깁니다. */
  public void delete(PendingRevocation pending) {
    jdbcClient
        .sql(
            "DELETE FROM apple_refresh_tokens"
                + " WHERE user_id = :userId AND refresh_token_enc = :refreshTokenEnc")
        .param("userId", pending.userId())
        .param("refreshTokenEnc", pending.refreshTokenEnc())
        .update();
  }

  private static BytesEncryptor encryptor(String base64Key) {
    byte[] key = Base64.getDecoder().decode(base64Key);
    if (key.length != KEY_BYTES) {
      throw new IllegalArgumentException("Apple token key must decode to 32 bytes");
    }
    return AesGcmBytesEncryptor.withSecretKey(new SecretKeySpec(key, "AES")).build();
  }

  public record PendingRevocation(
      UUID userId, String clientId, byte[] refreshTokenEnc, Instant requestedAt) {}
}
