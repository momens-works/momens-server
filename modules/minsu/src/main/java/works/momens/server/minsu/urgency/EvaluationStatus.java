package works.momens.server.minsu.urgency;

enum EvaluationStatus {
  PENDING("pending"),
  PROCESSING("processing"),
  EVALUATED("evaluated"),
  FAILED("failed");

  private final String value;

  EvaluationStatus(String value) {
    this.value = value;
  }

  String value() {
    return value;
  }
}
