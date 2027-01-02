package works.momens.server.web.project.dto.request;

import com.fasterxml.jackson.annotation.JsonSetter;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import tools.jackson.databind.annotation.JsonDeserialize;
import works.momens.server.common.api.ExpectedVersionDeserializer;

@Schema(description = "웹 마일스톤 수정 요청")
public final class UpdateWebMilestoneRequest {
  private String name;
  private LocalDate targetDate;
  private boolean targetDateSet;
  private Long version;

  @Schema(description = "마일스톤 이름")
  @JsonSetter("name")
  public void setName(String value) {
    name = value;
  }

  @Schema(description = "목표 날짜. null이면 날짜를 제거합니다.", format = "date", nullable = true)
  @JsonSetter("target_date")
  public void setTargetDate(LocalDate value) {
    targetDate = value;
    targetDateSet = true;
  }

  @Schema(description = "조회한 마일스톤 버전", minimum = "0", nullable = true)
  @JsonDeserialize(using = ExpectedVersionDeserializer.class)
  @JsonSetter("version")
  public void setVersion(Long value) {
    version = value;
  }

  public String name() {
    return name;
  }

  public LocalDate targetDate() {
    return targetDate;
  }

  @Schema(hidden = true)
  public boolean targetDateSet() {
    return targetDateSet;
  }

  public Long version() {
    return version;
  }
}
