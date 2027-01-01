package works.momens.server.auth.internal.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import works.momens.server.auth.AppleTokenRevocation;
import works.momens.server.auth.internal.apple.AppleOAuthClient;
import works.momens.server.auth.internal.apple.AppleRefreshTokenStore;
import works.momens.server.auth.internal.apple.AppleRefreshTokenStore.PendingRevocation;
import works.momens.server.auth.internal.config.AppleProperties;

@Slf4j
@Service
@RequiredArgsConstructor
public class AppleTokenRevocationService implements AppleTokenRevocation {

  private static final int BATCH_SIZE = 20;
  private static final Duration MIN_RETRY_DELAY = Duration.ofMinutes(1);
  private static final Duration MAX_RETRY_DELAY = Duration.ofHours(6);
  private static final Duration GIVE_UP_AFTER = Duration.ofDays(30);

  private final AppleRefreshTokenStore appleRefreshTokenStore;
  private final AppleOAuthClient appleOAuthClient;
  private final AppleProperties properties;
  private final Clock clock;

  @Override
  public void request(UUID userId) {
    appleRefreshTokenStore.requestRevocation(userId, clock.instant());
  }

  /**
   * Apple 호출 동안 DB 커넥션을 점유하지 않도록 트랜잭션을 열지 않습니다. Apple은 이미 폐기된 토큰에도 성공으로 응답하므로, 여러 인스턴스가 같은 토큰을 함께
   * 처리해도 안전해 잠금을 두지 않습니다.
   */
  @Scheduled(initialDelayString = "1m", fixedDelayString = "1s")
  public void revokeDue() {
    if (!properties.isConfigured()) {
      return;
    }
    try {
      appleRefreshTokenStore.findDueRevocations(clock.instant(), BATCH_SIZE).forEach(this::revoke);
    } catch (RuntimeException e) {
      log.error("apple token revocation run failed", e);
    }
  }

  private void revoke(PendingRevocation pending) {
    try {
      appleOAuthClient.revoke(pending.clientId(), appleRefreshTokenStore.decrypt(pending));
    } catch (RuntimeException e) {
      handleFailure(pending, e);
      return;
    }
    appleRefreshTokenStore.delete(pending);
    log.info("apple token revoked userId={}", pending.userId());
  }

  /** 서버 설정 오류와 토큰 문제를 Apple의 오류 코드로 확실히 구분할 수 없으므로 어떤 실패든 30일까지는 재시도합니다. */
  private void handleFailure(PendingRevocation pending, RuntimeException e) {
    Instant now = clock.instant();
    Duration elapsed = Duration.between(pending.requestedAt(), now);
    if (elapsed.compareTo(GIVE_UP_AFTER) >= 0) {
      appleRefreshTokenStore.delete(pending);
      log.error(
          "apple token revocation abandoned userId={} requestedAt={} reason={}",
          pending.userId(),
          pending.requestedAt(),
          e.getMessage());
      return;
    }
    Instant nextAttemptAt = now.plus(retryDelay(elapsed));
    appleRefreshTokenStore.postponeRevocation(pending, nextAttemptAt);
    log.warn(
        "apple token revocation failed userId={} nextAttemptAt={} reason={}",
        pending.userId(),
        nextAttemptAt,
        e.getMessage());
  }

  /** 지난 시간만큼 기다리면 간격이 약 두 배씩 늘어나므로 시도 횟수를 따로 저장하지 않습니다. */
  private static Duration retryDelay(Duration elapsed) {
    if (elapsed.compareTo(MIN_RETRY_DELAY) < 0) {
      return MIN_RETRY_DELAY;
    }
    return elapsed.compareTo(MAX_RETRY_DELAY) > 0 ? MAX_RETRY_DELAY : elapsed;
  }
}
