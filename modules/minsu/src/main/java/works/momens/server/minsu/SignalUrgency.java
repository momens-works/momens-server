package works.momens.server.minsu;

/** Minsu가 평가한 Signal의 시급도. 선언 순서가 급한 순서입니다. */
public enum SignalUrgency {
  HIGH("high"),
  MEDIUM("medium"),
  LOW("low");

  private final String value;

  SignalUrgency(String value) {
    this.value = value;
  }

  public String value() {
    return value;
  }
}
