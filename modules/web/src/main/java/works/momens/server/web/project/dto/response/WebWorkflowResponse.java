package works.momens.server.web.project.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.TaskWorkflow;

@Schema(description = "프로젝트 작업 상태와 라벨")
public record WebWorkflowResponse(
    @Schema(description = "그룹 및 표시 순서별 작업 상태") List<WebProjectState> states,
    @Schema(description = "이름순 프로젝트 라벨") List<WebProjectLabel> labels) {
  @Schema(description = "프로젝트 작업 상태")
  public record WebProjectState(
      @Schema(description = "상태 식별자") UUID id,
      @Schema(description = "상태 이름") String name,
      @Schema(description = "표시 색상") String color,
      @Schema(description = "상태 그룹") TaskStatus status,
      @Schema(description = "그룹 내 순서") int position,
      @Schema(description = "새 작업의 기본 상태 여부") @JsonProperty("is_default") boolean isDefault) {}

  @Schema(description = "프로젝트 라벨")
  public record WebProjectLabel(
      @Schema(description = "라벨 식별자") UUID id,
      @Schema(description = "라벨 이름") String name,
      @Schema(description = "표시 색상") String color) {}

  public static WebWorkflowResponse from(TaskWorkflow.Definition def) {
    return new WebWorkflowResponse(
        def.states().stream()
            .map(s ->
                new WebProjectState(
                    s.id(), s.name(), s.color(), s.status(), s.position(), s.isDefault()))
            .toList(),
        def.labels().stream().map(l -> new WebProjectLabel(l.id(), l.name(), l.color())).toList());
  }
}
