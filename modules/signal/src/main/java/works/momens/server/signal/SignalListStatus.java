package works.momens.server.signal;

import com.fasterxml.jackson.annotation.JsonValue;

/** Signal 목록을 나누는 처리 상태. dismiss한 Signal은 어느 쪽에도 속하지 않습니다. */
public enum SignalListStatus {
  UNPROCESSED("unprocessed"),
  /** 검토 완료하거나 태스크로 전환한 Signal. */
  REVIEWED("reviewed");

  private final String value;

  SignalListStatus(String value) {
    this.value = value;
  }

  @JsonValue
  public String value() {
    return value;
  }
}
