package works.momens.server.notification.dispatch;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 발송 원장 상태 지표.
 *
 * <p>gauge 콜백에서 DB를 조회하지 않도록 주기적으로 한 번 집계해 스냅샷을 교체하고, gauge는 그 값을 읽기만 한다(지표 규약).
 *
 * <p><b>push 설정에 걸지 않는다.</b> push를 끈 뒤 남은 pending을 보는 것이 이 지표의 용도이기 때문이다.
 *
 * <p>조회가 실패하면 직전 값이 남으므로 스냅샷 나이를 따로 낸다. 그 값이 주기보다 훨씬 크면 나머지 값을 믿으면 안 된다. 모든 인스턴스가 같은 전역 값을 보고하므로
 * 대시보드에서는 {@code sum}이 아니라 {@code max}로 묶는다.
 */
@Slf4j
@Component
class PushDeliveryMetrics {

  private static final String SECONDS = "seconds";

  private final PushDeliveryRepository repository;
  private final AtomicReference<Snapshot> snapshot = new AtomicReference<>(Snapshot.EMPTY);

  /** 마지막으로 성공한 스냅샷 시각. 첫 주기 전에도 나이가 0에서 자라도록 생성 시점으로 시작한다. */
  private volatile long refreshedAtNanos = System.nanoTime();

  /** 직전 주기가 실패했는지. 지속 실패를 매 주기 로그로 남기지 않기 위한 것이다. */
  private volatile boolean failing;

  PushDeliveryMetrics(PushDeliveryRepository repository, MeterRegistry meterRegistry) {
    this.repository = repository;
    Gauge.builder(
            "momens.notification.push.delivery.pending",
            this,
            metrics -> metrics.snapshot.get().pending())
        .register(meterRegistry);
    Gauge.builder(
            "momens.notification.push.delivery.oldest.pending.age",
            this,
            metrics -> metrics.snapshot.get().oldestPendingAgeSeconds())
        .baseUnit(SECONDS)
        .register(meterRegistry);
    Gauge.builder("momens.notification.push.delivery.snapshot.age", this, PushDeliveryMetrics::age)
        .baseUnit(SECONDS)
        .register(meterRegistry);
  }

  /** 실패하면 스냅샷과 나이를 갱신하지 않는다. 갱신하면 조회가 계속 실패하는 동안에도 나이가 0으로 유지돼 정지가 드러나지 않는다. */
  @Scheduled(fixedDelayString = "10s")
  void refresh() {
    try {
      PendingSnapshotRow row = repository.snapshotPending();
      snapshot.set(new Snapshot(row.getPending(), row.getOldestPendingAgeSeconds()));
      refreshedAtNanos = System.nanoTime();
      failing = false;
    } catch (RuntimeException e) {
      if (!failing) {
        failing = true;
        log.error("push 발송 원장 지표 스냅샷 갱신 실패. 복구까지 이 로그를 반복하지 않습니다", e);
      }
    }
  }

  private double age() {
    return (System.nanoTime() - refreshedAtNanos) / 1_000_000_000.0;
  }

  private record Snapshot(long pending, double oldestPendingAgeSeconds) {

    private static final Snapshot EMPTY = new Snapshot(0, 0);
  }
}
