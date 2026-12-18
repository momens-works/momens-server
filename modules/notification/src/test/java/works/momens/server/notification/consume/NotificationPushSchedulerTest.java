package works.momens.server.notification.consume;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.ref.Reference;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import works.momens.server.notification.dispatch.PushDispatcher;

class NotificationPushSchedulerTest {

  private static final String HEARTBEAT = "momens.notification.push.poll.heartbeat.age";

  private final SignalCreatedDeliveryMaterializer materializer =
      mock(SignalCreatedDeliveryMaterializer.class);
  private final PushDispatcher pushDispatcher = mock(PushDispatcher.class);
  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

  @Test
  @DisplayName("예외 없이 끝난 주기는 heartbeat 나이를 되돌린다")
  void resetsHeartbeatOnSuccess() throws InterruptedException {
    NotificationPushScheduler scheduler =
        new NotificationPushScheduler(materializer, pushDispatcher, meterRegistry);
    Thread.sleep(50);
    double before = heartbeat(scheduler);

    scheduler.poll();

    assertThat(heartbeat(scheduler)).isLessThan(before).isNotNegative();
  }

  @Test
  @DisplayName("예외로 끝난 주기는 heartbeat 나이를 되돌리지 않는다")
  void keepsHeartbeatGrowingOnFailure() throws InterruptedException {
    doThrow(new IllegalStateException("DB 장애")).when(pushDispatcher).runSendPass();
    NotificationPushScheduler scheduler =
        new NotificationPushScheduler(materializer, pushDispatcher, meterRegistry);
    Thread.sleep(30);
    double before = heartbeat(scheduler);

    scheduler.poll();

    assertThat(heartbeat(scheduler)).isGreaterThan(before);
  }

  @Test
  @DisplayName("materialize가 돌려준 소비 지연을 gauge로 낸다")
  void reportsOldestUnconsumedAge() {
    when(materializer.materialize()).thenReturn(Duration.ofMillis(7_500));
    NotificationPushScheduler scheduler =
        new NotificationPushScheduler(materializer, pushDispatcher, meterRegistry);

    scheduler.poll();

    assertThat(meterRegistry.get("momens.notification.push.oldest.unconsumed.age").gauge().value())
        .isEqualTo(7.5);
    Reference.reachabilityFence(scheduler);
  }

  // gauge는 관찰 대상 객체를 weak reference로만 참조하므로, 값을 읽은 직후까지 객체를 살려 둔다.
  private double heartbeat(NotificationPushScheduler scheduler) {
    double value = meterRegistry.get(HEARTBEAT).gauge().value();
    Reference.reachabilityFence(scheduler);
    return value;
  }
}
