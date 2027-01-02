package works.momens.server.minsu.urgency;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import works.momens.server.minsu.llm.LlmAttemptExecutor;

/** 시급도 평가의 실행기. 상한·포화·종료 동작은 {@link LlmAttemptExecutor}가 정한다. */
@Component
class SignalUrgencyExecutor implements DisposableBean {

  private final SignalUrgencyAttempt attempt;
  private final LlmAttemptExecutor executor;

  SignalUrgencyExecutor(
      SignalUrgencyAttempt attempt,
      MinsuSignalUrgencyProperties properties,
      MeterRegistry meterRegistry) {
    this.attempt = attempt;
    this.executor =
        new LlmAttemptExecutor(
            "minsu-signal-urgency",
            "momens.minsu.signal.urgency.hung.attempts",
            properties.execution(),
            meterRegistry);
  }

  int availableSlots() {
    return executor.availableSlots();
  }

  List<SignalUrgencyAttempt.Result> executeAll(List<String> signalJsons) {
    return executor.executeAll(
        signalJsons,
        attempt::run,
        signalJson -> SignalUrgencyAttempt.Result.failed(EvaluationOutcome.TIMEOUT),
        signalJson -> SignalUrgencyAttempt.Result.failed(EvaluationOutcome.PROVIDER_ERROR));
  }

  @Override
  public void destroy() {
    executor.shutdown();
  }
}
