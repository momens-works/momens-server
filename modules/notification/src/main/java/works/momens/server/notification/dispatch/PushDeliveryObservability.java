package works.momens.server.notification.dispatch;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import works.momens.server.notification.fcm.FcmClient;

/**
 * 발송 원장의 사건 지표.
 *
 * <p>상태 gauge는 {@link PushDeliveryMetrics}가 주기 스냅샷으로 낸다. 여기는 사건이 일어난 자리에서 올리는 counter·summary만 모은다.
 *
 * <p><b>영속 상태를 주장하는 지표는 커밋 후에 올린다.</b> counter는 롤백되지 않으므로 트랜잭션이 뒤집히면 원장과 지표가 갈린다. 상태를 바꾸지 않는 stale
 * 관측은 즉시 올린다.
 */
@Component
class PushDeliveryObservability {

  private static final String COMPLETION_ATTEMPTS =
      "momens.notification.push.delivery.completion.attempts";
  private static final String NO_REASON = "none";

  private final MeterRegistry meterRegistry;

  PushDeliveryObservability(MeterRegistry meterRegistry) {
    this.meterRegistry = meterRegistry;
    // 종료 조합이 코드에 고정돼 있어 부팅 시점에 0으로 등록한다(지표 규약의 "0 선등록").
    completionAttempts(DeliveryStatus.SENT.value(), NO_REASON);
    completionAttempts(DeliveryStatus.FAILED.value(), PushDeliveryLedger.CATEGORY_INVALID_TOKEN);
    completionAttempts(DeliveryStatus.FAILED.value(), PushDeliveryLedger.CATEGORY_RETRY_EXHAUSTED);
    completionAttempts(
        DeliveryStatus.CANCELLED.value(), PushDeliveryLedger.CATEGORY_INSTALLATION_MISMATCH);
    completionAttempts(
        DeliveryStatus.CANCELLED.value(), PushDeliveryLedger.CATEGORY_EVENT_UNAVAILABLE);
    completionAttempts(
        DeliveryStatus.CANCELLED.value(), PushDeliveryLedger.CATEGORY_RECIPIENT_NOT_MEMBER);
    reclaims();
    staleResults();
    FcmClient.TRANSIENT_ERROR_CODES.forEach(this::retryExhaustions);
    retryExhaustions(FcmClient.NO_ERROR_CODE);
  }

  /**
   * delivery가 종료될 때 결과·사유와 그때까지의 시도 횟수를 함께 남긴다. {@code _count}가 결과별 종료 건수, {@code _sum}이 종료된
   * delivery가 소모한 claim 수다. 설치 불일치는 첫 claim 전에도 닫히므로 시도 0이 기록될 수 있다.
   */
  void recordCompletion(PushDelivery delivery) {
    String outcome = delivery.getStatus();
    String reason =
        delivery.getFailureCategory() == null ? NO_REASON : delivery.getFailureCategory();
    int attempts = delivery.getAttemptCount();
    afterCommit(() -> completionAttempts(outcome, reason).record(attempts));
  }

  /** lease가 만료돼 다시 claim한 수. 회수 직후 시도 한도나 설치 불일치로 바로 닫히는 행도 포함한다. */
  void recordReclaims(long count) {
    if (count > 0) {
      afterCommit(() -> reclaims().increment(count));
    }
  }

  /**
   * claim token 불일치로 반영하지 않은 lease 갱신·결과 기록·취소 수. 이미 다른 claim이 가져간 delivery라는 뜻이며, 회수 수와 함께 오르면
   * lease가 짧다는 신호다.
   */
  void recordStaleResult() {
    staleResults().increment();
  }

  /**
   * 재시도 한도에 걸려 종료된 delivery의 마지막 시도 오류 코드. 종료 지표의 {@code retry_exhausted}만으로는 payload 오류처럼 서버가 고칠
   * 실패와 FCM 장애처럼 기다릴 실패가 구분되지 않는다. 오류 코드 없이 닫히는 잔여 행과 네트워크 오류는 {@code none}이다.
   */
  void recordRetryExhaustion(String errorCode) {
    afterCommit(() -> retryExhaustions(errorCode).increment());
  }

  private DistributionSummary completionAttempts(String outcome, String completionReason) {
    return DistributionSummary.builder(COMPLETION_ATTEMPTS)
        .baseUnit("attempts")
        .tag("outcome", outcome)
        .tag("completion.reason", completionReason)
        .register(meterRegistry);
  }

  private Counter reclaims() {
    return meterRegistry.counter("momens.notification.push.delivery.reclaims");
  }

  private Counter retryExhaustions(String failureReason) {
    return meterRegistry.counter(
        "momens.notification.push.delivery.retry.exhaustions", "failure.reason", failureReason);
  }

  private Counter staleResults() {
    return meterRegistry.counter("momens.notification.push.delivery.stale.results");
  }

  /** 활성 트랜잭션이 커밋된 뒤에 실행한다. 트랜잭션이 없으면 즉시 실행한다. */
  private static void afterCommit(Runnable record) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      record.run();
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            record.run();
          }
        });
  }
}
