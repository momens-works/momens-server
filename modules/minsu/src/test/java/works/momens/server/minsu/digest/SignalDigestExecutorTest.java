package works.momens.server.minsu.digest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.minsu.llm.LlmExecutionProperties;

/**
 * 요약 문단 실행기가 시도 결과를 요약 문단 결과로 바꾸고 task draft와 구분된 자기 이름으로 지표를 내는지 검증한다.
 *
 * <p>상한·포화·hung 증감은 {@code LlmAttemptExecutorTest}가 검증한다.
 */
class SignalDigestExecutorTest {

  private final SignalDigestAttempt attempt = mock(SignalDigestAttempt.class);
  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private final SignalDigestExecutor executor =
      new SignalDigestExecutor(
          attempt,
          new MinsuSignalDigestProperties(
              true,
              new LlmExecutionProperties(
                  Duration.ofMillis(50),
                  Duration.ofMillis(100),
                  Duration.ofSeconds(1),
                  2,
                  List.of(Duration.ofSeconds(1)),
                  2)),
          meterRegistry);

  @AfterEach
  void shutdown() {
    executor.destroy();
  }

  @Test
  @DisplayName("상한을 넘긴 시도는 재시도할 수 있는 timeout으로 판정한다")
  void mapsTimeoutToTimeoutOutcome() {
    when(attempt.run(any()))
        .thenAnswer(invocation -> {
          Thread.sleep(Duration.ofSeconds(10));
          return null;
        });

    List<SignalDigestAttempt.Result> results = executor.executeAll(List.of(signals()));

    assertThat(results)
        .extracting(SignalDigestAttempt.Result::outcome)
        .containsExactly(GenerationOutcome.TIMEOUT);
  }

  @Test
  @DisplayName("예상하지 못한 예외로 끝난 시도는 재시도할 수 있는 provider 오류로 판정한다")
  void treatsUnexpectedExceptionAsProviderError() {
    when(attempt.run(any())).thenThrow(new IllegalStateException("예상하지 못한 오류"));

    List<SignalDigestAttempt.Result> results = executor.executeAll(List.of(signals()));

    assertThat(results)
        .extracting(SignalDigestAttempt.Result::outcome)
        .containsExactly(GenerationOutcome.PROVIDER_ERROR);
  }

  @Test
  @DisplayName("실행기 상태와 hung 시도 수를 요약 문단 이름으로 낸다")
  void publishesMetricsUnderDigestNames() {
    assertThat(meterRegistry.get("momens.minsu.signal.digest.hung.attempts").gauge().value())
        .isZero();
    assertThat(meterRegistry.get("executor.active").tag("name", "minsu-signal-digest").gauge())
        .isNotNull();
  }

  private static List<SignalDigestInput.Signal> signals() {
    return List.of(new SignalDigestInput.Signal("risk", "결제 실패 증가", "카드 결제 실패가 늘었다", "high"));
  }
}
