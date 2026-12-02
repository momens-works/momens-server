package works.momens.server.minsu.draft.config;

import io.micrometer.core.instrument.MeterRegistry;
import works.momens.server.minsu.llm.LlmConfigStatus;
import works.momens.server.minsu.llm.LlmConfigValidity;
import works.momens.server.minsu.llm.LlmUseCase;

public final class MinsuConfigStatus {

  private final boolean enabled;
  private final LlmConfigValidity validity;

  public MinsuConfigStatus(
      MinsuTaskDraftProperties taskDraft, LlmConfigStatus llmStatus, MeterRegistry meterRegistry) {
    enabled = taskDraft.enabled();
    validity =
        new LlmConfigValidity(LlmUseCase.SIGNAL_TASK_DRAFT, enabled, llmStatus, meterRegistry);
  }

  public boolean enabled() {
    return enabled;
  }

  public boolean valid() {
    return validity.valid();
  }
}
