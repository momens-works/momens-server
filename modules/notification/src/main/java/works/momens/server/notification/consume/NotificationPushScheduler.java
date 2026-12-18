package works.momens.server.notification.consume;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import works.momens.server.notification.dispatch.PushDispatcher;

/** materialization이 없어도 매 주기 발송 패스를 실행해 재시도와 재시작 후 남은 pending을 회수합니다. push 비활성 시 이 빈은 등록되지 않습니다. */
@Slf4j
@Component
@ConditionalOnProperty(name = "momens.notification.push.enabled", havingValue = "true")
class NotificationPushScheduler {

  private final SignalCreatedDeliveryMaterializer materializer;
  private final PushDispatcher pushDispatcher;

  /** 마지막으로 예외 없이 끝난 주기 시각. 아래 두 gauge는 이 빈과 함께 push 설정에 걸려 있어, push가 꺼져 있으면 등록되지 않는다. */
  private volatile long lastSuccessNanos = System.nanoTime();

  /**
   * 이 인스턴스가 직전 주기에 소비하기 전 본 가장 오래된 미소비 event의 나이. outbox는 push와 무관하게 쌓이므로, push가 꺼진 동안 0을 보고하지 않도록
   * 이 빈에 둔다. {@code materialize()}가 예외로 끝나면 갱신하지 않으며 그 상태는 heartbeat가 본다.
   */
  private volatile double oldestUnconsumedAgeSeconds;

  NotificationPushScheduler(
      SignalCreatedDeliveryMaterializer materializer,
      PushDispatcher pushDispatcher,
      MeterRegistry meterRegistry) {
    this.materializer = materializer;
    this.pushDispatcher = pushDispatcher;
    Gauge.builder(
            "momens.notification.push.poll.heartbeat.age",
            this,
            NotificationPushScheduler::heartbeatAge)
        .baseUnit("seconds")
        .register(meterRegistry);
    Gauge.builder(
            "momens.notification.push.oldest.unconsumed.age",
            this,
            scheduler -> scheduler.oldestUnconsumedAgeSeconds)
        .baseUnit("seconds")
        .register(meterRegistry);
  }

  @Scheduled(fixedDelayString = "1s")
  void poll() {
    try {
      oldestUnconsumedAgeSeconds = materializer.materialize().toMillis() / 1000.0;
      pushDispatcher.runSendPass();
      // 예외 없이 끝난 주기만 갱신한다. catch에서도 갱신하면 매 주기 실패하는 상태가 정상으로 보인다.
      lastSuccessNanos = System.nanoTime();
    } catch (RuntimeException e) {
      // watermark가 전진하지 않았으므로 다음 주기가 같은 구간을 다시 시도한다(at-least-once).
      log.error("signal push 폴링 실패", e);
    }
  }

  private double heartbeatAge() {
    return (System.nanoTime() - lastSuccessNanos) / 1_000_000_000.0;
  }
}
