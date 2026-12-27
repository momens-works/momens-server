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

  void revokeActiveBySessionScope(
      UUID userId,
      ClientType clientType,
      String device,
      Instant authenticatedAt,
      Instant revokedAt);

  void revokeAllByUserId(UUID userId, Instant revokedAt);
}
