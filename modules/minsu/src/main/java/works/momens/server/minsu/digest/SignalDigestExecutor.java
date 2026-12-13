package works.momens.server.minsu.digest;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.minsu.llm.LlmAttemptExecutor;

/** 요약 문단 생성의 실행기. 상한·포화·종료 동작은 {@link LlmAttemptExecutor}가 정한다. */
@Component
class SignalDigestExecutor implements DisposableBean {

  private final SignalDigestAttempt attempt;
  private final LlmAttemptExecutor executor;

  SignalDigestExecutor(
      SignalDigestAttempt attempt,
      MinsuSignalDigestProperties properties,
      MeterRegistry meterRegistry) {
    this.attempt = attempt;
    this.executor =
        new LlmAttemptExecutor(
            "minsu-signal-digest",
            "momens.minsu.signal.digest.hung.attempts",
            properties.execution(),
            meterRegistry);
  }

  int availableSlots() {
    return executor.availableSlots();
  }

  /** 상한을 넘긴 시도는 {@code TIMEOUT}, 예상하지 못한 예외로 끝난 시도는 {@code PROVIDER_ERROR}로 판정해 재시도로 넘긴다. */
  List<SignalDigestAttempt.Result> executeAll(List<List<SignalDigestInput.Signal>> inputs) {
    return executor.executeAll(
        inputs,
        attempt::run,
        signals -> SignalDigestAttempt.Result.failed(GenerationOutcome.TIMEOUT),
        signals -> SignalDigestAttempt.Result.failed(GenerationOutcome.PROVIDER_ERROR));
  }

  @Override
  public void destroy() {
    executor.shutdown();
  }
}
