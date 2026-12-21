package works.momens.server.web.project.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import works.momens.server.project.milestone.MilestoneDetail;
import works.momens.server.project.milestone.MilestoneHealthStatus;
import works.momens.server.project.milestone.MilestoneStatus;

@Schema(description = "웹 마일스톤 응답")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WebMilestoneResponse(
    UUID id,
    UUID projectId,
    String name,
    @Schema(nullable = true) String description,
    @Schema(nullable = true) LocalDate targetDate,
    @Schema(implementation = MilestoneStatus.class) String status,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) List<UUID> ownerUserIds,
    @Schema(implementation = MilestoneHealthStatus.class) String healthStatus,
    int progress,
    @Schema(nullable = true) String summary,
    @Schema(nullable = true) Instant lastContextAt,
    Instant createdAt,
    Instant updatedAt,
    @Schema(description = "수정 충돌 확인용 버전", minimum = "0") long version) {

  public static WebMilestoneResponse from(MilestoneDetail milestone) {
    return new WebMilestoneResponse(
        milestone.id(),
        milestone.projectId(),
        milestone.name(),
        milestone.description(),
        milestone.targetDate(),
        milestone.status(),
        milestone.ownerUserIds(),
        milestone.healthStatus(),
        milestone.progress(),
        milestone.summary(),
        milestone.lastContextAt(),
        milestone.createdAt(),
        milestone.updatedAt(),
        milestone.version());
  }
}
