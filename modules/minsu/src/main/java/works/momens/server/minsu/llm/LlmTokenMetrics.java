package works.momens.server.minsu.llm;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class LlmTokenMetrics {

  private final MeterRegistry meterRegistry;

  public LlmTokenMetrics(MeterRegistry meterRegistry) {
    this.meterRegistry = meterRegistry;
  }

  /**
   * {@code total}은 태그 값으로 두지 않는다. {@code type}을 가로질러 합산하면 이중 계상이라 "모든 태그를 가로지른 집계가 의미를 가져야 한다"는 지표
   * 규약(docs/rules/observability.md)에 어긋난다. 합계가 필요하면 집계로 구한다.
   *
   * <p>다만 <b>합으로 복원할 수 있는 것은 tool을 쓰지 않는 지금 구성에서만이다.</b> Google GenAI의 {@code totalTokenCount}는
   * {@code toolUsePromptTokenCount}도 포함하므로, tool을 쓰게 되면 그 몫이 세 값 어디에도 잡히지 않는다. 그때는 {@code
   * tool_use_prompt}를 별도 {@code type}으로 추가해야 한다.
   *
   * <p>{@code provider}·{@code model}이 런타임 선택이라 이 지표는 규약의 "0 선등록" 대상이 아니다.
   */
  public void record(ModelSelection selection, LlmResponse.TokenUsage usage) {
    record("prompt", selection, usage.prompt());
    record("candidate", selection, usage.candidate());
    record("thoughts", selection, usage.thoughts());
  }

  private void record(String type, ModelSelection selection, int count) {
    DistributionSummary.builder("momens.minsu.llm.tokens")
        .baseUnit("tokens")
        .tag("use.case", selection.useCase().tag())
        .tag("provider", selection.provider())
        .tag("model", selection.model())
        .tag("type", type)
        .register(meterRegistry)
        .record(count);
  }
}
