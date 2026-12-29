package works.momens.server.minsu.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import works.momens.server.minsu.MinsuQuery.Evidence;
import works.momens.server.minsu.llm.LlmConfigStatus;
import works.momens.server.minsu.llm.LlmResponse;
import works.momens.server.minsu.llm.MinsuJson;
import works.momens.server.minsu.llm.MinsuLlmProperties;
import works.momens.server.minsu.llm.ModelSelection;

class QueryAnswerGeneratorTest {
  @ParameterizedTest
  @DisplayName("답변 설정 상태를 기록하고 기능이 켜져 있으면서 설정이 유효할 때만 모델을 호출한다")
  @CsvSource({"false, false, 1, 0", "false, true, 1, 0", "true, false, 0, 0", "true, true, 1, 1"})
  void recordsConfigAndGatesModelCalls(
      boolean enabled, boolean valid, int gauge, int expectedCalls) {
    var registry = new SimpleMeterRegistry();
    var status = mock(LlmConfigStatus.class);
    when(status.valid()).thenReturn(valid);
    when(status.providerTag()).thenReturn("google");
    when(status.modelTag()).thenReturn("model");
    var calls = new AtomicInteger();
    var timeout = Duration.ofSeconds(3);
    var generator =
        new QueryAnswerGenerator(
            new MinsuQueryProperties(null, timeout, enabled),
            new MinsuLlmProperties(
                "google", "model", timeout, new MinsuLlmProperties.Google("project", "global")),
            status,
            useCase -> new ModelSelection(useCase, "google", "model", "project", "global"),
            new MinsuJson(),
            (selection, request, duration) -> {
              calls.incrementAndGet();
              return new LlmResponse(
                  true, "STOP", "{\"answer\":\"화요일 [1]\"}", null, LlmResponse.TokenUsage.EMPTY);
            },
            registry);
    assertThat(
            registry
                .get("momens.minsu.llm.config.valid")
                .tags("use.case", "query_answer", "enabled", Boolean.toString(enabled))
                .gauge()
                .value())
        .isEqualTo(gauge);
    var evidence = new Evidence(UUID.randomUUID(), "NOTION", null, "출시", "화요일 출시", null, null);
    assertThat(generator.answer("출시일", List.of(evidence)))
        .isEqualTo(expectedCalls == 1 ? "화요일 [1]" : null);
    assertThat(calls).hasValue(expectedCalls);
  }
}
