package works.momens.server.signal;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Signal 목록의 정렬 기준. 생성 시각으로 정렬하고, 같으면 같은 방향의 id 순서를 따릅니다. {@code URGENCY}는 Minsu가 평가한 시급도가 높은 순서이며,
 * 시급도가 같으면 {@code LATEST}와 같습니다.
 */
public enum SignalSort {
  LATEST("latest"),
  OLDEST("oldest"),
  URGENCY("urgency");

  private final String value;

  SignalSort(String value) {
    this.value = value;
  }

  @JsonValue
  public String value() {
    return value;
  }
}
