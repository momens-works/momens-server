package works.momens.server.mobile.board.dto.response;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import works.momens.server.mobile.board.MobileTaskCard;
import works.momens.server.mobile.board.MobileTaskGroup;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskStatus;

/**
 * 앱의 응답 모델이 {@code title}과 {@code description}을 기본값 없는 필수 값으로 선언하므로, 두 필드를 제거하면 앱에서 역직렬화가 실패합니다.
 * 제거는 MOM-1112에서 다룹니다.
 */
@Schema(description = "프로젝트 작업 보드 응답")
public record TaskBoardResponse(
    @Schema(description = "화면 제목", example = "프로젝트 태스크") String title,
    @Schema(description = "화면에 표시하지 않는 부제. 항상 빈 문자열을 반환합니다.") String description,
    @Schema(
            description =
                "상태별 작업 그룹 목록. `in_progress`, `todo`, `done`, `cancelled`, `backlog` 순서이며 작업이 없는 그룹도 포함합니다.")
        List<GroupResponse> groups) {

  private static final String BOARD_TITLE = "프로젝트 태스크";

  @Schema(description = "상태 그룹")
  public record GroupResponse(
      @Schema(description = "그룹 키", implementation = TaskStatus.class, example = "todo")
          String groupKey,
      @Schema(description = "그룹 라벨", example = "할 일") String label,
      @Schema(description = "필터 적용 후 그룹 작업 수") int count,
      @Schema(description = "그룹 작업 목록") List<TaskCardResponse> tasks) {}

  @Schema(description = "보드 작업 카드")
  public record TaskCardResponse(
      @Schema(description = "작업 식별자") UUID id,
      @Schema(description = "제목") String title,
      @ArraySchema(
              arraySchema =
                  @Schema(
                      description =
                          "role 목록입니다. enum에 선언된 순서로 정렬하며, role이 지정되지 않은 경우 빈 배열을 반환합니다."),
              schema = @Schema(implementation = TaskRole.class))
          List<String> roles,
      @Schema(
              description =
                  "`roles`로 대체된 필드입니다. `roles`의 첫 번째 값을 반환하며, 지정된 role이 없으면 `null`을 반환합니다.",
              implementation = TaskRole.class,
              example = "pm",
              nullable = true,
              deprecated = true)
          String role,
      @Schema(description = "담당자 정보. 미지정 시 null") @Nullable AssigneeResponse assignee,
      @Schema(description = "우선순위", implementation = TaskPriority.class, example = "low")
          String priority,
      @Schema(description = "마감일. 미설정 시 null", example = "2026-09-25", nullable = true)
          LocalDate dueDate,
      @Schema(description = "연결된 소스 수") int materialCount) {}

  @Schema(name = "TaskCardAssignee", description = "카드에 표시할 담당자 정보")
  public record AssigneeResponse(
      @Schema(description = "사용자 식별자") UUID id, @Schema(description = "담당자 이름") String name) {}

  public static TaskBoardResponse from(List<MobileTaskGroup> groups) {
    return new TaskBoardResponse(
        BOARD_TITLE, "", groups.stream().map(TaskBoardResponse::toGroup).toList());
  }

  private static GroupResponse toGroup(MobileTaskGroup group) {
    List<TaskCardResponse> cards =
        group.tasks().stream()
            .map(card ->
                new TaskCardResponse(
                    card.id(),
                    card.title(),
                    card.roles(),
                    card.roles().isEmpty() ? null : card.roles().getFirst(),
                    toAssignee(card.assignee()),
                    card.priority(),
                    card.dueDate(),
                    card.materialCount()))
            .toList();
    return new GroupResponse(group.status().key(), group.status().label(), cards.size(), cards);
  }

  private static AssigneeResponse toAssignee(MobileTaskCard.Assignee assignee) {
    if (assignee == null) {
      return null;
    }
    return new AssigneeResponse(assignee.id(), assignee.name());
  }
}
