package works.momens.server.minsu.digest;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import works.momens.server.minsu.llm.LlmConfigStatus;
import works.momens.server.minsu.llm.LlmConfigValidity;
import works.momens.server.minsu.llm.LlmUseCase;
import works.momens.server.minsu.llm.ModelSelection;

@Component
class SignalDigestObservability {

  private static final String OBSERVATION_NAME = "momens.minsu.signal.digest.generate";
  private static final String COMPLETION_ATTEMPTS =
      "momens.minsu.signal.digest.completion.attempts";

  private final MeterRegistry meterRegistry;
  private final ObservationRegistry observationRegistry;
  private final LlmConfigValidity llmConfigValidity;

  SignalDigestObservability(
      MeterRegistry meterRegistry,
      ObservationRegistry observationRegistry,
      MinsuSignalDigestProperties properties,
      LlmConfigStatus llmStatus) {
    this.meterRegistry = meterRegistry;
    this.observationRegistry = observationRegistry;
    this.llmConfigValidity =
        new LlmConfigValidity(
            LlmUseCase.SIGNAL_DIGEST, properties.enabled(), llmStatus, meterRegistry);
    for (CompletionReason reason : CompletionReason.values()) {
      completionAttempts(reason);
    }
  }

  Observation startProvider(ModelSelection selection, String promptVersion) {
    return Observation.start(OBSERVATION_NAME, observationRegistry)
        .lowCardinalityKeyValue("provider", selection.provider())
        .lowCardinalityKeyValue("model", selection.model())
        .lowCardinalityKeyValue("prompt.version", promptVersion);
  }

  void completeProvider(Observation observation, GenerationOutcome outcome, Throwable error) {
    observation.lowCardinalityKeyValue("outcome", outcome.value());
    if (error != null) {
      observation.error(error);
    }
    observation.stop();
  }

  void recordCompletion(CompletionReason reason, int attemptCount) {
    afterCommit(() -> completionAttempts(reason).record(attemptCount));
  }

  private DistributionSummary completionAttempts(CompletionReason reason) {
    return DistributionSummary.builder(COMPLETION_ATTEMPTS)
        .baseUnit("attempts")
        .tag("completion.reason", reason.value())
        .register(meterRegistry);
  }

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
