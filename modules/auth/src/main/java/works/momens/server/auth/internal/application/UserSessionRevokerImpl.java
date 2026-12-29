package works.momens.server.auth.internal.application;

import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.auth.UserSessionRevoker;
import works.momens.server.auth.internal.refresh.RefreshTokenStore;

@Service
@RequiredArgsConstructor
class UserSessionRevokerImpl implements UserSessionRevoker {

  private final RefreshTokenStore refreshTokenStore;
  private final Clock clock;

  @Override
  @Transactional
  public void revokeAll(UUID userId) {
    refreshTokenStore.revokeAllByUserId(userId, clock.instant());
  }
}
