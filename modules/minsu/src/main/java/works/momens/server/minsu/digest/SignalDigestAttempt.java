package works.momens.server.minsu.digest;

import io.micrometer.observation.Observation;
import java.time.Duration;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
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

@Slf4j
@Component
class SignalDigestAttempt {

  private final MinsuSignalDigestProperties properties;
  private final LlmConfigStatus llmStatus;
  private final ModelSelectionPolicy selectionPolicy;
  private final LlmClient llmClient;
  private final SignalDigestPrompt prompt;
  private final MinsuJson json;
  private final SignalDigestObservability observability;

  SignalDigestAttempt(
      MinsuSignalDigestProperties properties,
      LlmConfigStatus llmStatus,
      ModelSelectionPolicy selectionPolicy,
      LlmClient llmClient,
      SignalDigestPrompt prompt,
      MinsuJson json,
      SignalDigestObservability observability) {
    this.properties = properties;
    this.llmStatus = llmStatus;
    this.selectionPolicy = selectionPolicy;
    this.llmClient = llmClient;
    this.prompt = prompt;
    this.json = json;
    this.observability = observability;
  }

  Result run(List<SignalDigestInput.Signal> signals) {
    if (!llmStatus.valid()) {
      return Result.failed(GenerationOutcome.INVALID_CONFIG);
    }
    if (signals.isEmpty()) {
      return Result.failed(GenerationOutcome.INSUFFICIENT_CONTEXT);
    }
    ModelSelection selection = selectionPolicy.select(LlmUseCase.SIGNAL_DIGEST);
    LlmRequest request = prompt.render(signals);
    Observation observation = observability.startProvider(selection, request.promptVersion());
    long startedAt = System.nanoTime();
    try {
      LlmResponse response =
          llmClient.generate(selection, request, properties.execution().providerTimeout());
      Result result = validate(response);
      observability.completeProvider(observation, result.outcome(), null);
      if (result.outcome() == GenerationOutcome.INVALID_OUTPUT) {
        log.warn(
            "요약 문단 생성 결과가 유효하지 않습니다 provider={} model={} durationMs={}",
            selection.provider(),
            selection.model(),
            elapsedMillis(startedAt));
      }
      return result;
    } catch (RuntimeException e) {
      GenerationOutcome outcome =
          e instanceof LlmTimeoutException
              ? GenerationOutcome.TIMEOUT
              : GenerationOutcome.PROVIDER_ERROR;
      observability.completeProvider(observation, outcome, e);
      log.warn(
          "요약 문단 생성을 위한 LLM 호출에 실패했습니다 provider={} model={} durationMs={} outcome={}",
          selection.provider(),
          selection.model(),
          elapsedMillis(startedAt),
          outcome.value());
      return Result.failed(outcome);
    }
  }

  private Result validate(LlmResponse response) {
    if (!response.candidatePresent()
        || !"STOP".equalsIgnoreCase(response.finishReason())
        || response.text() == null) {
      return Result.failed(GenerationOutcome.INVALID_OUTPUT);
    }
    String summary =
        json.read(response.text(), SummaryResponse.class)
            .map(SummaryResponse::summary)
            .map(String::strip)
            .orElse("");
    if (summary.isEmpty()
        || summary.codePointCount(0, summary.length()) > SignalDigestPrompt.SUMMARY_MAX_LENGTH) {
      return Result.failed(GenerationOutcome.INVALID_OUTPUT);
    }
    return new Result(summary, GenerationOutcome.GENERATED);
  }

  private static long elapsedMillis(long startedAt) {
    return Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
  }

  record Result(String summary, GenerationOutcome outcome) {

    static Result failed(GenerationOutcome outcome) {
      return new Result(null, outcome);
    }
  }

  record SummaryResponse(String summary) {}
}
