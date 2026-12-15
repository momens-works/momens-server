package works.momens.server.minsu.digest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import works.momens.server.minsu.llm.LlmConfigStatus;

class SignalDigestSchedulerTest {

  private final SignalDigestGenerationLedger ledger = mock(SignalDigestGenerationLedger.class);
  private final SignalDigestExecutor executor = mock(SignalDigestExecutor.class);
  private final LlmConfigStatus llmStatus = mock(LlmConfigStatus.class);
  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private final SignalDigestScheduler scheduler =
      new SignalDigestScheduler(ledger, executor, llmStatus, meterRegistry);

  @Test
  @DisplayName("실패한 주기는 heartbeat를 갱신하지 않는다")
  void doesNotRefreshHeartbeatOnFailedPass() throws InterruptedException {
    when(llmStatus.valid()).thenReturn(true);
    when(executor.availableSlots()).thenReturn(1);
    when(ledger.claimDue(1)).thenThrow(new IllegalStateException("DB 연결 실패"));
    Thread.sleep(20);
    double beforeFailure = heartbeatAge();

    scheduler.run();

    // 실패한 주기에도 갱신하면 매 주기 실패하는 상태가 정상으로 보인다. 나이가 계속 자라야 정지가 드러난다.
    assertThat(heartbeatAge()).isGreaterThan(beforeFailure);
  }

  @Test
  @DisplayName("성공한 주기는 heartbeat를 되돌린다")
  void refreshesHeartbeatOnSuccessfulPass() throws InterruptedException {
    when(llmStatus.valid()).thenReturn(true);
    when(executor.availableSlots()).thenReturn(1);
    when(ledger.claimDue(1)).thenReturn(List.of());
    Thread.sleep(20);
    double beforeSuccess = heartbeatAge();

    scheduler.run();

    assertThat(heartbeatAge()).isLessThan(beforeSuccess);
  }

  private double heartbeatAge() {
    return meterRegistry.get("momens.minsu.signal.digest.heartbeat.age").gauge().value();
  }
}
