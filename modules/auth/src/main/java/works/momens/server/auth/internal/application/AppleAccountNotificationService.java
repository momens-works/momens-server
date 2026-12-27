package works.momens.server.auth.internal.application;

import java.time.Clock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.auth.internal.apple.AppleAccountNotification;
import works.momens.server.auth.internal.apple.AppleRefreshTokenStore;
import works.momens.server.auth.internal.apple.AppleTokenVerifier;
import works.momens.server.auth.internal.refresh.RefreshTokenStore;
import works.momens.server.user.IdentityProvider;
import works.momens.server.user.UserService;

@Slf4j
@Service
@RequiredArgsConstructor
public class AppleAccountNotificationService {

  private final AppleTokenVerifier appleTokenVerifier;
  private final AppleRefreshTokenStore appleRefreshTokenStore;
  private final RefreshTokenStore refreshTokenStore;
  private final UserService userService;
  private final TransactionTemplate transactionTemplate;
  private final Clock clock;

  /**
   * Apple 공개 키 조회에 따른 외부 요청이 DB 트랜잭션을 장시간 점유하지 않도록 합니다. 알림 처리와 토큰 재발급이 동시에 진행되더라도 종료 대상 세션에서는 더 이상
   * 토큰을 재발급받을 수 없어야 합니다.
   */
  public void process(String payload) {
    AppleAccountNotification notification = appleTokenVerifier.verifyNotification(payload);
    if (notification.endsSessions()) {
      transactionTemplate.executeWithoutResult(status -> endSessions(notification));
    }
  }

  private void endSessions(AppleAccountNotification notification) {
    userService
        .lockByIdentity(IdentityProvider.APPLE, notification.sub())
        .ifPresent(user -> {
          refreshTokenStore.revokeAuthenticatedUntil(
              user.id(), notification.eventTime(), clock.instant());
          appleRefreshTokenStore.deleteSavedUntil(user.id(), notification.eventTime());
          log.info(
              "apple account sessions revoked userId={} eventTime={}",
              user.id(),
              notification.eventTime());
        });
  }
}
