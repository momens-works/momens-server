package works.momens.server.minsu.urgency;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.stereotype.Component;
import works.momens.server.minsu.llm.LlmConfigStatus;
import works.momens.server.minsu.llm.LlmConfigValidity;
import works.momens.server.minsu.llm.LlmUseCase;
import works.momens.server.minsu.llm.ModelSelection;

@Component
class SignalUrgencyObservability {

  private static final String OBSERVATION_NAME = "momens.minsu.signal.urgency.evaluate";

  private final ObservationRegistry observationRegistry;
  // gauge는 대상을 약한 참조로 잡으므로 필드로 보관해야 지표가 유지됩니다.
  private final LlmConfigValidity llmConfigValidity;

  SignalUrgencyObservability(
      MeterRegistry meterRegistry,
      ObservationRegistry observationRegistry,
      MinsuSignalUrgencyProperties properties,
      LlmConfigStatus llmStatus) {
    this.observationRegistry = observationRegistry;
    this.llmConfigValidity =
        new LlmConfigValidity(
            LlmUseCase.SIGNAL_URGENCY, properties.enabled(), llmStatus, meterRegistry);
  }

  Observation startProvider(ModelSelection selection, String promptVersion) {
    return Observation.start(OBSERVATION_NAME, observationRegistry)
        .lowCardinalityKeyValue("provider", selection.provider())
        .lowCardinalityKeyValue("model", selection.model())
        .lowCardinalityKeyValue("prompt.version", promptVersion);
  }

  void completeProvider(Observation observation, EvaluationOutcome outcome, Throwable error) {
    observation.lowCardinalityKeyValue("outcome", outcome.value());
    if (error != null) {
      observation.error(error);
    }
    observation.stop();
  }
}
