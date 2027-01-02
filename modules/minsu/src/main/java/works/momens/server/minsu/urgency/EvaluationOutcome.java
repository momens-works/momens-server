package works.momens.server.minsu.urgency;

enum EvaluationOutcome {
  EVALUATED("evaluated"),
  TIMEOUT("timeout"),
  PROVIDER_ERROR("provider_error"),
  INVALID_OUTPUT("invalid_output");

  private final String value;

  EvaluationOutcome(String value) {
    this.value = value;
  }

  String value() {
    return value;
  }
}
