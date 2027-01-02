package works.momens.server.minsu.llm;

public enum LlmUseCase {
  SIGNAL_TASK_DRAFT("signal_task_draft"),
  SIGNAL_DIGEST("signal_digest"),
  SIGNAL_URGENCY("signal_urgency");

  private final String tag;

  LlmUseCase(String tag) {
    this.tag = tag;
  }

  public String tag() {
    return tag;
  }
}
