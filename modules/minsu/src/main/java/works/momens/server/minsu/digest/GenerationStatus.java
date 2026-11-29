package works.momens.server.minsu.digest;

enum GenerationStatus {
  PENDING("pending"),
  PROCESSING("processing"),
  COMPLETED("completed");

  private final String value;

  GenerationStatus(String value) {
    this.value = value;
  }

  String value() {
    return value;
  }
}
