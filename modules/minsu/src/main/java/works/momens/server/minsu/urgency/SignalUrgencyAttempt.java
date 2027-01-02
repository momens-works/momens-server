package works.momens.server.minsu.urgency;

import io.micrometer.observation.Observation;
import java.util.Arrays;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import works.momens.server.minsu.SignalUrgency;
import works.momens.server.minsu.llm.LlmClient;
import works.momens.server.minsu.llm.LlmRequest;
import works.momens.server.minsu.llm.LlmResponse;
import works.momens.server.minsu.llm.LlmTimeoutException;
import works.momens.server.minsu.llm.LlmUseCase;
import works.momens.server.minsu.llm.MinsuJson;
import works.momens.server.minsu.llm.ModelSelection;
import works.momens.server.minsu.llm.ModelSelectionPolicy;

@Slf4j
@Component
@RequiredArgsConstructor
class SignalUrgencyAttempt {

  private final MinsuSignalUrgencyProperties properties;
  private final ModelSelectionPolicy selectionPolicy;
  private final LlmClient llmClient;
  private final SignalUrgencyPrompt prompt;
  private final MinsuJson json;
  private final SignalUrgencyObservability observability;

  Result run(String signalJson) {
    ModelSelection selection = selectionPolicy.select(LlmUseCase.SIGNAL_URGENCY);
    LlmRequest request = prompt.render(signalJson);
    Observation observation = observability.startProvider(selection, request.promptVersion());
    try {
      LlmResponse response =
          llmClient.generate(selection, request, properties.execution().providerTimeout());
      Result result =
          parse(response)
              .map(urgency -> new Result(urgency, EvaluationOutcome.EVALUATED))
              .orElseGet(() -> Result.failed(EvaluationOutcome.INVALID_OUTPUT));
      observability.completeProvider(observation, result.outcome(), null);
      return result;
    } catch (RuntimeException e) {
      EvaluationOutcome outcome =
          e instanceof LlmTimeoutException
              ? EvaluationOutcome.TIMEOUT
              : EvaluationOutcome.PROVIDER_ERROR;
      observability.completeProvider(observation, outcome, e);
      log.warn(
          "시그널 시급도 평가를 위한 LLM 호출에 실패했습니다 provider={} model={} outcome={}",
          selection.provider(),
          selection.model(),
          outcome.value());
      return Result.failed(outcome);
    }
  }

  private Optional<SignalUrgency> parse(LlmResponse response) {
    if (!response.candidatePresent()
        || !"STOP".equalsIgnoreCase(response.finishReason())
        || response.text() == null) {
      return Optional.empty();
    }
    return json.read(response.text(), UrgencyResponse.class)
        .flatMap(parsed ->
            Arrays.stream(SignalUrgency.values())
                .filter(urgency -> urgency.value().equals(parsed.urgency()))
                .findFirst());
  }

  record Result(SignalUrgency urgency, EvaluationOutcome outcome) {

    static Result failed(EvaluationOutcome outcome) {
      return new Result(null, outcome);
    }
  }

  record UrgencyResponse(String urgency) {}
}
