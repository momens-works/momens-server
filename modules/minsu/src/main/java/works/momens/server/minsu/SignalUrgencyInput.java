package works.momens.server.minsu;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record SignalUrgencyInput(UUID workspaceId, UUID signalId, Signal signal) {

  /**
   * @param createdAt 마감이 얼마나 남았는지 판단하는 기준 시각. 본문의 날짜와 비교하므로 팀이 사용하는 시간대로 전달합니다.
   */
  public record Signal(
      @JsonSerialize(using = ToStringSerializer.class) OffsetDateTime createdAt,
      String type,
      String title,
      String description,
      String impact,
      List<Evidence> evidence) {

    public Signal {
      evidence = List.copyOf(evidence);
    }
  }

  public record Evidence(String target, String change, String impact) {}
}
