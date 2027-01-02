package works.momens.server.web.task.dto.request;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.hibernate.validator.constraints.UniqueElements;
import works.momens.server.project.task.TaskPolicy;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskStatus;

@Schema(description = "웹 작업 생성 요청")
public record CreateWebTaskRequest(
    @Schema(description = "작업 제목", requiredMode = Schema.RequiredMode.REQUIRED)
        @Size(max = TaskPolicy.TITLE_MAX_LENGTH)
        String title,
    @Schema(description = "작업 설명. `[@표시이름](momens://user/<UUID>)` 링크는 멘션으로 저장합니다.")
        String description,
    @Schema(description = "작업 상태 그룹. 상태와 그룹을 모두 생략하면 프로젝트 기본 상태를 사용합니다.") TaskStatus status,
    @Schema(description = "마일스톤 식별자", format = "uuid") UUID milestoneId,
    @Schema(description = "작업 우선순위", defaultValue = "medium") TaskPriority priority,
    @ArraySchema(
            arraySchema = @Schema(description = "role 목록. 생략하면 role이 지정되지 않은 태스크를 생성합니다."),
            uniqueItems = true)
        @Size(min = 1)
        @UniqueElements
        List<@NotNull TaskRole> roles,
    @Schema(description = "담당자 식별자", format = "uuid") UUID assigneeId,
    @Schema(description = "마감일", format = "date") LocalDate dueDate,
    @Schema(description = "프로젝트 작업 상태 식별자") UUID stateId,
    @ArraySchema(arraySchema = @Schema(description = "프로젝트 라벨 식별자 목록"), uniqueItems = true)
        @UniqueElements
        List<@NotNull UUID> labelIds,
    @Schema(description = "시작일", format = "date") LocalDate startDate) {}
