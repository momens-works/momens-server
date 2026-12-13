package works.momens.server.minsu.digest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.minsu.llm.LlmExecutionProperties;

/** 요약 문단 실행기가 상한을 넘긴 시도를 task draft와 구분된 자기 지표로 기록하는지 검증한다. */
class SignalDigestExecutorTest {

  private static final Duration ATTEMPT_TIMEOUT = Duration.ofMillis(300);

  private final SignalDigestAttempt attempt = mock(SignalDigestAttempt.class);
  private final CountDownLatch release = new CountDownLatch(1);
  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private SignalDigestExecutor executor;

  @AfterEach
  void releaseHungAttempts() {
    release.countDown();
    if (executor != null) {
      executor.destroy();
    }
  }

  @Test
  @DisplayName("상한을 넘긴 시도는 timeout으로 판정하고 요약 문단 hung 지표에 센다")
  void recordsHungAttemptsUnderDigestMetric() throws InterruptedException {
    executor = executor();
    when(attempt.run(any())).thenAnswer(invocation -> blockIgnoringInterrupt());

    List<SignalDigestAttempt.Result> results = executor.executeAll(List.of(signals(), signals()));

    assertThat(results)
        .extracting(SignalDigestAttempt.Result::outcome)
        .containsExactly(GenerationOutcome.TIMEOUT, GenerationOutcome.TIMEOUT);
    assertThat(hungAttempts()).isEqualTo(2);
    // 실행기 상태도 호출 용도별 name 태그로 구분된다.
    assertThat(
            meterRegistry.get("executor.active").tag("name", "minsu-signal-digest").gauge().value())
        .isEqualTo(2);

    assertThat(executor.availableSlots()).isZero();

    // 늦게라도 돌아오면 hung 수가 내려오고 슬롯이 회수된다.
    release.countDown();
    assertThat(awaitHungAttempts(0)).isZero();
    assertThat(awaitAvailableSlots(2)).isEqualTo(2);
  }

  @Test
  @DisplayName("시작하기 전에 상한이 지나 취소된 시도는 hung으로 세지 않는다")
  void doesNotCountAttemptCancelledBeforeStart() throws InterruptedException {
    executor = executor();
    when(attempt.run(any())).thenAnswer(invocation -> blockIgnoringInterrupt());

    // 슬롯은 둘인데 셋을 넘긴다. 셋째는 대기열에 있다가 시작하기 전에 취소된다.
    List<SignalDigestAttempt.Result> results =
        executor.executeAll(List.of(signals(), signals(), signals()));

    assertThat(results)
        .extracting(SignalDigestAttempt.Result::outcome)
        .containsOnly(GenerationOutcome.TIMEOUT);
    // 실행되지 않은 시도는 돌아와서 차감할 기회가 없으므로, 세면 값이 영구히 남는다.
    assertThat(hungAttempts()).isEqualTo(2);

    release.countDown();
    assertThat(awaitHungAttempts(0)).isZero();
  }

  @Test
  @DisplayName("예상하지 못한 예외로 끝난 시도는 재시도할 수 있는 provider 오류로 판정한다")
  void treatsUnexpectedExceptionAsProviderError() {
    executor = executor();
    when(attempt.run(any())).thenThrow(new IllegalStateException("예상하지 못한 오류"));

    List<SignalDigestAttempt.Result> results = executor.executeAll(List.of(signals()));

    assertThat(results)
        .extracting(SignalDigestAttempt.Result::outcome)
        .containsExactly(GenerationOutcome.PROVIDER_ERROR);
  }

  private SignalDigestExecutor executor() {
    return new SignalDigestExecutor(
        attempt,
        new MinsuSignalDigestProperties(
            true,
            new LlmExecutionProperties(
                Duration.ofMillis(100),
                ATTEMPT_TIMEOUT,
                Duration.ofSeconds(1),
                2,
                List.of(Duration.ofSeconds(1)),
                2)),
        meterRegistry);
  }

  private double hungAttempts() {
    return meterRegistry.get("momens.minsu.signal.digest.hung.attempts").gauge().value();
  }

  /** 멈춘 호출이 풀려나는 것은 다른 스레드에서 일어나므로 값이 내려올 때까지 짧게 기다린다. */
  private double awaitHungAttempts(double expected) throws InterruptedException {
    for (int i = 0; i < 50; i++) {
      if (hungAttempts() == expected) {
        return expected;
      }
      Thread.sleep(100);
    }
    return hungAttempts();
  }

  /** hung 수가 내려온 뒤에도 스레드가 작업을 마치기까지 잠깐 걸리므로 빈 슬롯 수도 기다린다. */
  private int awaitAvailableSlots(int expected) throws InterruptedException {
    for (int i = 0; i < 50; i++) {
      if (executor.availableSlots() == expected) {
        return expected;
      }
      Thread.sleep(100);
    }
    return executor.availableSlots();
  }

  /** interrupt에 응답하지 않는 호출. 멈춘 SDK·ADC 호출이 스레드를 놓지 않는 상황을 흉내 낸다. */
  private SignalDigestAttempt.Result blockIgnoringInterrupt() {
    boolean released = false;
    while (!released) {
      try {
        released = release.await(1, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        // 그대로 삼킨다. 이것이 이 테스트가 재현하려는 성질이다.
      }
    }
    return new SignalDigestAttempt.Result("늦게 도착", GenerationOutcome.GENERATED);
  }

  private static List<SignalDigestInput.Signal> signals() {
    return List.of(new SignalDigestInput.Signal("risk", "결제 실패 증가", "카드 결제 실패가 늘었다", "high"));
  }
}
