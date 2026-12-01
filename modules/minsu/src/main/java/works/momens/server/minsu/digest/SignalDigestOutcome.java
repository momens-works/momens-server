package works.momens.server.minsu.digest;

enum SignalDigestOutcome {
  GENERATED("generated"),
  INVALID_CONFIG("invalid_config"),
  INSUFFICIENT_CONTEXT("insufficient_context"),
  TIMEOUT("timeout"),
  PROVIDER_ERROR("provider_error"),
  INVALID_OUTPUT("invalid_output");

  private final String value;

  SignalDigestOutcome(String value) {
    this.value = value;
  }

  String value() {
    return value;
  }
}
