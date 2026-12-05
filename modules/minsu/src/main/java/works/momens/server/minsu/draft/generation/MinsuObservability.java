package works.momens.server.minsu.draft.generation;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.util.Locale;
import org.springframework.stereotype.Component;
import works.momens.server.minsu.llm.ModelSelection;

@Component
final class MinsuObservability {

  static final String OBSERVATION_NAME = "momens.minsu.task.draft.generate";

  private final MeterRegistry meterRegistry;
  private final ObservationRegistry observationRegistry;

  MinsuObservability(MeterRegistry meterRegistry, ObservationRegistry observationRegistry) {
    this.meterRegistry = meterRegistry;
    this.observationRegistry = observationRegistry;
    // 사건이 없어도 시계열이 존재하도록 미리 등록한다(지표 규약). 태그 값이 enum에서 오므로 조합이
    // 부팅 시점에 모두 정해진다. 등록하지 않으면 재시작 후 첫 생성 전까지 rate()가 값을 내지 못해
    // 그 구간이 장애와 구분되지 않는다.
    for (GenerationOutcome outcome : GenerationOutcome.values()) {
      requestCounter(outcome);
    }
  }

  /** {@code mode}는 동기 요청 경로와 비동기 실행 경로를 나눠 보기 위한 tag다. 값이 둘뿐이라 카디널리티가 늘지 않는다. */
  Observation startProvider(ModelSelection selection, String promptVersion, GenerationMode mode) {
    return Observation.start(OBSERVATION_NAME, observationRegistry)
        .lowCardinalityKeyValue("provider", selection.provider())
        .lowCardinalityKeyValue("model", selection.model())
        .lowCardinalityKeyValue("prompt.version", promptVersion)
        .lowCardinalityKeyValue("mode", mode.tag());
  }

  void completeProvider(
      Observation observation, GenerationOutcome outcome, String finishReason, Throwable error) {
    observation
        .lowCardinalityKeyValue("outcome", outcome.outcome())
        .lowCardinalityKeyValue("fallback.reason", outcome.reason())
        .lowCardinalityKeyValue("finish.reason", safeFinishReason(finishReason));
    if (error != null) {
      observation.error(error);
    }
    observation.stop();
  }

  void recordRequest(GenerationOutcome outcome) {
    requestCounter(outcome).increment();
  }

  private Counter requestCounter(GenerationOutcome outcome) {
    return meterRegistry.counter(
        "momens.minsu.task.draft.requests",
        "outcome",
        outcome.outcome(),
        "fallback.reason",
        outcome.reason());
  }

  private static String safeFinishReason(String finishReason) {
    return finishReason == null || finishReason.isBlank()
        ? "none"
        : finishReason.toLowerCase(Locale.ROOT);
  }
}
