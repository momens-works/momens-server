package works.momens.server.minsu.digest;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.util.List;
import org.springframework.stereotype.Component;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.minsu.llm.LlmClient;
import works.momens.server.minsu.llm.LlmConfigStatus;
import works.momens.server.minsu.llm.LlmRequest;
import works.momens.server.minsu.llm.LlmResponse;
import works.momens.server.minsu.llm.LlmTimeoutException;
import works.momens.server.minsu.llm.LlmUseCase;
import works.momens.server.minsu.llm.MinsuJson;
import works.momens.server.minsu.llm.ModelSelection;
import works.momens.server.minsu.llm.ModelSelectionPolicy;

@Component
class SignalDigestAttempt {

  static final String OBSERVATION_NAME = "momens.minsu.signal.digest.generate";

  private final MinsuSignalDigestProperties properties;
  private final LlmConfigStatus llmStatus;
  private final ModelSelectionPolicy selectionPolicy;
  private final LlmClient llmClient;
  private final SignalDigestPrompt prompt;
  private final MinsuJson json;
  private final ObservationRegistry observationRegistry;

  SignalDigestAttempt(
      MinsuSignalDigestProperties properties,
      LlmConfigStatus llmStatus,
      ModelSelectionPolicy selectionPolicy,
      LlmClient llmClient,
      SignalDigestPrompt prompt,
      MinsuJson json,
      ObservationRegistry observationRegistry) {
    this.properties = properties;
    this.llmStatus = llmStatus;
    this.selectionPolicy = selectionPolicy;
    this.llmClient = llmClient;
    this.prompt = prompt;
    this.json = json;
    this.observationRegistry = observationRegistry;
  }

  Result run(List<SignalDigestInput.Signal> signals) {
    if (!llmStatus.valid()) {
      return Result.failed(SignalDigestOutcome.INVALID_CONFIG);
    }
    if (signals.isEmpty()) {
      return Result.failed(SignalDigestOutcome.INSUFFICIENT_CONTEXT);
    }
    ModelSelection selection = selectionPolicy.select(LlmUseCase.SIGNAL_DIGEST);
    LlmRequest request = prompt.render(signals);
    Observation observation =
        Observation.start(OBSERVATION_NAME, observationRegistry)
            .lowCardinalityKeyValue("provider", selection.provider())
            .lowCardinalityKeyValue("model", selection.model())
            .lowCardinalityKeyValue("prompt.version", request.promptVersion());
    try {
      LlmResponse response =
          llmClient.generate(selection, request, properties.execution().providerTimeout());
      Result result = validate(response);
      stop(observation, result.outcome(), null);
      return result;
    } catch (RuntimeException e) {
      SignalDigestOutcome outcome =
          e instanceof LlmTimeoutException
              ? SignalDigestOutcome.TIMEOUT
              : SignalDigestOutcome.PROVIDER_ERROR;
      stop(observation, outcome, e);
      return Result.failed(outcome);
    }
  }

  private Result validate(LlmResponse response) {
    if (!response.candidatePresent() || response.text() == null) {
      return Result.failed(SignalDigestOutcome.INVALID_OUTPUT);
    }
    String summary =
        json.read(response.text(), SummaryResponse.class)
            .map(SummaryResponse::summary)
            .map(String::strip)
            .orElse("");
    if (summary.isEmpty()
        || summary.codePointCount(0, summary.length()) > SignalDigestPrompt.SUMMARY_MAX_LENGTH) {
      return Result.failed(SignalDigestOutcome.INVALID_OUTPUT);
    }
    return new Result(summary, SignalDigestOutcome.GENERATED);
  }

  private static void stop(Observation observation, SignalDigestOutcome outcome, Throwable error) {
    observation.lowCardinalityKeyValue("outcome", outcome.value());
    if (error != null) {
      observation.error(error);
    }
    observation.stop();
  }

  record Result(String summary, SignalDigestOutcome outcome) {

    static Result failed(SignalDigestOutcome outcome) {
      return new Result(null, outcome);
    }
  }

  record SummaryResponse(String summary) {}
}
