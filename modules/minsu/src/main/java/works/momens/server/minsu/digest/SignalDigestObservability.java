package works.momens.server.minsu.digest;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import works.momens.server.minsu.llm.LlmConfigStatus;
import works.momens.server.minsu.llm.LlmConfigValidity;
import works.momens.server.minsu.llm.LlmUseCase;

@Component
class SignalDigestObservability {

  private static final String COMPLETION_ATTEMPTS =
      "momens.minsu.signal.digest.completion.attempts";

  private final MeterRegistry meterRegistry;
  private final LlmConfigValidity llmConfigValidity;

  SignalDigestObservability(
      MeterRegistry meterRegistry,
      MinsuSignalDigestProperties properties,
      LlmConfigStatus llmStatus) {
    this.meterRegistry = meterRegistry;
    this.llmConfigValidity =
        new LlmConfigValidity(
            LlmUseCase.SIGNAL_DIGEST, properties.enabled(), llmStatus, meterRegistry);
    for (CompletionReason reason : CompletionReason.values()) {
      completionAttempts(reason);
    }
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
