package works.momens.server.minsu.llm;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

public final class LlmConfigValidity {

  private final boolean valid;

  public LlmConfigValidity(
      LlmUseCase useCase, boolean enabled, LlmConfigStatus llmStatus, MeterRegistry meterRegistry) {
    valid = !enabled || llmStatus.valid();

    Gauge.builder("momens.minsu.llm.config.valid", this, validity -> validity.valid ? 1 : 0)
        .description("Minsu LLM deployment configuration validity")
        .tag("use.case", useCase.tag())
        .tag("enabled", Boolean.toString(enabled))
        .tag("provider", llmStatus.providerTag())
        .tag("model", llmStatus.modelTag())
        .register(meterRegistry);

    if (!valid) {
      llmStatus.logInvalid(useCase);
    }
  }

  public boolean valid() {
    return valid;
  }
}
