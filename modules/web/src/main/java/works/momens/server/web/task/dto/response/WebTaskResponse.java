package works.momens.server.web.task.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import works.momens.server.project.task.TaskOrigin;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.signal.SignalReader;

@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "웹 작업")
public record WebTaskResponse(
    @Schema(description = "작업 식별자", example = "30d9e9fe-f43b-4097-a88e-dc19f0a5b025") UUID id,
    @Schema(description = "소속 프로젝트 식별자") UUID projectId,
    @Schema(description = "마일스톤 식별자", nullable = true) UUID milestoneId,
    @Schema(description = "사람이 읽는 작업 레이블", example = "MOM-861", nullable = true) String label,
    @Schema(description = "제목", example = "로그인 화면 구현") String title,
    @Schema(description = "설명", nullable = true) String description,
    @Schema(description = "상태", implementation = TaskStatus.class, example = "todo") String status,
    @Schema(description = "우선순위", implementation = TaskPriority.class, example = "medium")
        String priority,
    @ArraySchema(
            arraySchema =
                @Schema(
                    description =
                        "role 목록입니다. `items.enum`에 나열된 순서로 정렬되며, 지정된 role이 없으면 빈 배열을 반환합니다."),
            schema = @Schema(implementation = TaskRole.class))
        List<String> roles,
    @Schema(description = "담당자 식별자", nullable = true) UUID assigneeId,
    @ArraySchema(
            arraySchema =
                @Schema(
                    description =
                        "협업자 사용자 식별자 목록입니다. 식별자 문자열 순으로 정렬되며, 협업자가 없으면 빈 배열을 반환합니다. 워크스페이스를 떠난 사용자도 남을 수 있습니다."),
            schema = @Schema(format = "uuid"))
        List<UUID> collaboratorIds,
    @Schema(description = "만든 사람 식별자. 만든 사람이 저장되지 않은 작업에는 없습니다.", nullable = true) UUID creatorId,
    @Schema(description = "마감일", example = "2026-08-31", nullable = true) LocalDate dueDate,
    @Schema(description = "생성 시각(UTC)", example = "2026-08-20T00:00:00Z") Instant createdAt,
    @Schema(description = "수정 시각(UTC)", example = "2026-08-20T00:00:00Z") Instant updatedAt,
    @Schema(description = "수정 충돌 확인용 버전", minimum = "0") long version,
    @Schema(description = "작업을 만든 방식", implementation = TaskOrigin.class, example = "signal")
        String originType,
    @Schema(description = "작업을 만든 Signal. 직접 만든 작업이거나 Signal이 삭제되면 없습니다.", nullable = true)
        @Nullable TaskOriginSignalResponse originSignal,
    @Schema(description = "프로젝트 작업 상태 식별자") UUID stateId,
    @Schema(description = "프로젝트 라벨 식별자 목록") List<UUID> labelIds,
    @Schema(description = "시작일", format = "date", nullable = true) @Nullable LocalDate startDate,
    @Schema(description = "연결된 Signal 수", minimum = "0") long signalCount) {
  public static WebTaskResponse from(
      TaskSnapshot task, SignalReader.@Nullable Snapshot originSignal) {
    return from(task, originSignal, originSignal == null ? 0 : 1);
  }

  public static WebTaskResponse from(
      TaskSnapshot task, SignalReader.@Nullable Snapshot originSignal, long signalCount) {
    return new WebTaskResponse(
        task.id(),
        task.projectId(),
        task.milestoneId(),
        task.label(),
        task.title(),
        task.description(),
        task.status(),
        task.priority(),
        task.roles(),
        task.assigneeId(),
        task.collaboratorIds(),
        task.creatorId(),
        task.dueDate(),
        task.createdAt(),
        task.updatedAt(),
        task.version(),
        task.originType(),
        originSignal == null ? null : TaskOriginSignalResponse.from(originSignal),
        task.stateId(),
        task.labelIds(),
        task.startDate(),
        signalCount);
  }
}
