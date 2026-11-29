package works.momens.server.minsu.digest;

enum CompletionReason {
  GENERATED("generated"),
  RETRY_EXHAUSTED("retry_exhausted"),
  INVALID_CONFIG("invalid_config"),
  INSUFFICIENT_CONTEXT("insufficient_context"),
  DEADLINE_EXCEEDED("deadline_exceeded");

  private final String value;

  CompletionReason(String value) {
    this.value = value;
  }

  String value() {
    return value;
  }
}
