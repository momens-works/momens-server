package works.momens.server.web.project.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import works.momens.server.project.core.ProjectDetail;
import works.momens.server.project.core.ProjectHealthStatus;
import works.momens.server.project.core.ProjectStatus;

@Schema(description = "웹 프로젝트 응답")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WebProjectResponse(
    UUID id,
    UUID workspaceId,
    @Schema(nullable = true) String label,
    String name,
    @Schema(nullable = true) String description,
    @Schema(implementation = ProjectStatus.class) String status,
    UUID ownerId,
    @Schema(description = "소유자 식별자 목록. owner_id에 해당하는 사용자가 맨 앞에 위치합니다.") List<UUID> ownerUserIds,
    @Schema(nullable = true) LocalDate targetDate,
    @Schema(implementation = ProjectHealthStatus.class) String healthStatus,
    @Schema(nullable = true) String summary,
    int unresolvedCount,
    int vocSignalCount,
    @Schema(nullable = true) Instant lastContextAt,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Object> metadata,
    Instant createdAt,
    Instant updatedAt) {

  public static WebProjectResponse from(ProjectDetail project) {
    return new WebProjectResponse(
        project.id(),
        project.workspaceId(),
        project.label(),
        project.name(),
        project.description(),
        project.status(),
        project.ownerId(),
        project.ownerUserIds(),
        project.targetDate(),
        project.healthStatus(),
        project.summary(),
        project.unresolvedCount(),
        project.vocSignalCount(),
        project.lastContextAt(),
        project.metadata(),
        project.createdAt(),
        project.updatedAt());
  }
}
