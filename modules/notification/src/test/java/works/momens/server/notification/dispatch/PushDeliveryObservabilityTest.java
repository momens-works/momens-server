package works.momens.server.notification.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PushDeliveryObservabilityTest {

  @Test
  @DisplayName("종료 조합과 회수·stale·재시도 소진 counter를 부팅 시점에 0으로 등록한다")
  void preRegistersFixedTagCombinations() {
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    new PushDeliveryObservability(meterRegistry);

    assertThat(
            meterRegistry.get("momens.notification.push.delivery.completion.attempts").summaries())
        .extracting(summary ->
            summary.getId().getTag("outcome") + "/" + summary.getId().getTag("completion.reason"))
        .containsExactlyInAnyOrder(
            "sent/none",
            "failed/invalid_token",
            "failed/retry_exhausted",
            "cancelled/installation_mismatch",
            "cancelled/event_unavailable",
            "cancelled/recipient_not_member");
    assertThat(meterRegistry.get("momens.notification.push.delivery.reclaims").counter().count())
        .isZero();
    assertThat(
            meterRegistry.get("momens.notification.push.delivery.stale.results").counter().count())
        .isZero();
    assertThat(meterRegistry.get("momens.notification.push.delivery.retry.exhaustions").counters())
        .extracting(counter -> counter.getId().getTag("failure.reason"))
        .containsExactlyInAnyOrder(
            "invalid_argument",
            "third_party_auth_error",
            "internal",
            "quota_exceeded",
            "unavailable",
            "none");
  }
}
