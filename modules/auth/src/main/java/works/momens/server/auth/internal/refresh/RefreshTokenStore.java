package works.momens.server.auth.internal.refresh;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenStore {

  RefreshToken save(
      UUID userId,
      String tokenHash,
      ClientType clientType,
      String device,
      Instant authenticatedAt,
      Instant expiresAt);

  /** 토큰 행을 잠그지 않고 소유자만 조회합니다. */
  Optional<UUID> findUserIdByTokenHash(String tokenHash);

  /** 토큰 행을 잠그고 조회합니다. */
  Optional<RefreshToken> findByTokenHash(String tokenHash);

  void revoke(RefreshToken refreshToken, Instant revokedAt);

  /** 동일한 로그인에서 발급된 활성 토큰만 폐기하며, 별도로 로그인한 세션의 토큰에는 영향을 주지 않습니다. */
  void revokeActiveBySessionScope(
      UUID userId,
      ClientType clientType,
      String device,
      Instant authenticatedAt,
      Instant revokedAt);

  /** 지정한 시각까지 로그인한 모든 세션의 refresh token을 폐기합니다. 해당 시각 이후에 토큰을 재발급받았더라도 기존 로그인 세션은 폐기 대상에 포함됩니다. */
  void revokeAuthenticatedUntil(UUID userId, Instant authenticatedUntil, Instant revokedAt);

  void revokeAllByUserId(UUID userId, Instant revokedAt);
}
