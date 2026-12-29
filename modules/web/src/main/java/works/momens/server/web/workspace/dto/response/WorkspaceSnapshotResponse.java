package works.momens.server.web.workspace.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import works.momens.server.memory.ConfirmedMemoryDetail;
import works.momens.server.memory.ConfirmedMemoryStatus;
import works.momens.server.memory.MemoryCandidateDetail;
import works.momens.server.memory.MemoryCandidateStatus;
import works.momens.server.project.blocker.BlockedEntityType;
import works.momens.server.project.blocker.BlockerDetail;
import works.momens.server.project.blocker.BlockerStatus;
import works.momens.server.project.core.ProjectDetail;
import works.momens.server.project.core.ProjectHealthStatus;
import works.momens.server.project.core.ProjectStatus;
import works.momens.server.project.milestone.MilestoneDetail;
import works.momens.server.project.milestone.MilestoneHealthStatus;
import works.momens.server.project.milestone.MilestoneStatus;
import works.momens.server.project.task.TaskOrigin;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.signal.SignalReader;
import works.momens.server.signal.SignalType;
import works.momens.server.source.LegacySourceRefDetail;
import works.momens.server.web.workspace.WorkspaceMemberView;
import works.momens.server.workspace.core.WorkspaceDetail;

public record WorkspaceSnapshotResponse(
    WorkspaceResponse workspace,
    List<WorkspaceMemberResponse> members,
    List<SnapshotProjectResponse> projects,
    List<SnapshotMilestoneResponse> milestones,
    List<SnapshotTaskResponse> tasks,
    List<SnapshotBlockerResponse> blockers,
    List<SnapshotMemoryCandidateResponse> memoryCandidates,
    List<SnapshotMemoryResponse> memories,
    List<SnapshotTaskContextResponse> taskContexts,
    @Schema(description = "메모리가 연결된 프로젝트의 컨텍스트 목록. 연결이 없는 프로젝트는 생략하며, 연결한 대상이 모두 삭제됐으면 빈 배열로 남깁니다.")
        List<SnapshotProjectContextResponse> projectContexts,
    @Schema(
            description =
                "관련 프로젝트나 근거가 연결된 마일스톤의 컨텍스트 목록. 연결이 없는 마일스톤은 생략하며, 연결한 대상이 모두 삭제됐으면 빈 배열로 남깁니다.")
        List<SnapshotMilestoneContextResponse> milestoneContexts,
    @Schema(
            description =
                "memory_candidates, memories, task_contexts, milestone_contexts가 참조하는 모든 소스 목록. 생성 시각 내림차순이며, 삭제된 소스는 제외합니다.")
        List<SnapshotSourceRefResponse> sourceRefs) {

  public static WorkspaceSnapshotResponse from(
      WorkspaceDetail workspace,
      List<WorkspaceMemberView> members,
      List<ProjectDetail> projects,
      List<MilestoneDetail> milestones,
      List<TaskSnapshot> tasks,
      Map<UUID, SignalReader.Snapshot> originSignalsById,
      List<BlockerDetail> blockers,
      List<MemoryCandidateDetail> candidates,
      List<ConfirmedMemoryDetail> memories,
      List<SnapshotTaskContextResponse> taskContexts,
      List<SnapshotProjectContextResponse> projectContexts,
      List<SnapshotMilestoneContextResponse> milestoneContexts,
      List<LegacySourceRefDetail> sourceRefs) {
    return new WorkspaceSnapshotResponse(
        WorkspaceResponse.from(workspace),
        members.stream().map(WorkspaceMemberResponse::from).toList(),
        projects.stream().map(SnapshotProjectResponse::from).toList(),
        milestones.stream().map(SnapshotMilestoneResponse::from).toList(),
        tasks.stream()
            .map(task ->
                SnapshotTaskResponse.from(task, originSignalsById.get(task.originSignalId())))
            .toList(),
        blockers.stream().map(SnapshotBlockerResponse::from).toList(),
        candidates.stream().map(SnapshotMemoryCandidateResponse::from).toList(),
        memories.stream().map(SnapshotMemoryResponse::from).toList(),
        taskContexts,
        projectContexts,
        milestoneContexts,
        sourceRefs.stream().map(SnapshotSourceRefResponse::from).toList());
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record SnapshotProjectResponse(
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
    static SnapshotProjectResponse from(ProjectDetail project) {
      return new SnapshotProjectResponse(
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

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record SnapshotMilestoneResponse(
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
      long version) {
    static SnapshotMilestoneResponse from(MilestoneDetail milestone) {
      return new SnapshotMilestoneResponse(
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

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record SnapshotTaskResponse(
      UUID id,
      UUID projectId,
      @Schema(nullable = true) UUID milestoneId,
      @Schema(nullable = true) String label,
      String title,
      @Schema(nullable = true) String description,
      @Schema(implementation = TaskStatus.class) String status,
      @Schema(implementation = TaskPriority.class) String priority,
      @ArraySchema(schema = @Schema(implementation = TaskRole.class)) List<String> roles,
      @Schema(nullable = true) UUID assigneeId,
      @ArraySchema(
              arraySchema =
                  @Schema(
                      description =
                          "협업자 사용자 식별자 목록입니다. 식별자 문자열 순으로 정렬되며, 협업자가 없으면 빈 배열을 반환합니다. 워크스페이스를 떠난 사용자도 남을 수 있습니다."),
              schema = @Schema(format = "uuid"))
          List<UUID> collaboratorIds,
      @Schema(nullable = true) UUID creatorId,
      @Schema(nullable = true) LocalDate dueDate,
      Instant createdAt,
      Instant updatedAt,
      long version,
      @Schema(implementation = TaskOrigin.class) String originType,
      @Schema(nullable = true) @Nullable SnapshotTaskOriginSignalResponse originSignal) {
    static SnapshotTaskResponse from(
        TaskSnapshot task, SignalReader.@Nullable Snapshot originSignal) {
      return new SnapshotTaskResponse(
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
          originSignal == null ? null : SnapshotTaskOriginSignalResponse.from(originSignal));
    }
  }

  public record SnapshotTaskOriginSignalResponse(
      UUID id, @Schema(implementation = SignalType.class) String type, String title) {
    static SnapshotTaskOriginSignalResponse from(SignalReader.Snapshot signal) {
      return new SnapshotTaskOriginSignalResponse(signal.id(), signal.type(), signal.title());
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record SnapshotBlockerResponse(
      UUID id,
      UUID workspaceId,
      String description,
      @Schema(implementation = BlockerStatus.class) String status,
      @Schema(implementation = BlockedEntityType.class) String blockedEntityType,
      UUID blockedEntityId,
      Instant createdAt,
      Instant updatedAt,
      @Schema(nullable = true) Instant resolvedAt) {
    static SnapshotBlockerResponse from(BlockerDetail blocker) {
      return new SnapshotBlockerResponse(
          blocker.id(),
          blocker.workspaceId(),
          blocker.description(),
          blocker.status(),
          blocker.blockedEntityType(),
          blocker.blockedEntityId(),
          blocker.createdAt(),
          blocker.updatedAt(),
          blocker.resolvedAt());
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record SnapshotMemoryCandidateResponse(
      UUID id,
      UUID workspaceId,
      @Schema(nullable = true) String label,
      String candidateType,
      String title,
      @Schema(nullable = true) String summary,
      @Schema(nullable = true) String body,
      @Schema(nullable = true) Double confidence,
      @Schema(nullable = true) Double importance,
      @Schema(implementation = MemoryCandidateStatus.class) String status,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<UUID> sourceRefIds,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<UUID> relatedEntityIds,
      String proposedBy,
      @Schema(nullable = true) Instant reviewedAt,
      @Schema(nullable = true) UUID reviewedByUserId,
      @Schema(nullable = true) String rejectionReason,
      @Schema(nullable = true) Instant expiresAt,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Object> metadata,
      Instant createdAt,
      Instant updatedAt) {
    static SnapshotMemoryCandidateResponse from(MemoryCandidateDetail candidate) {
      return new SnapshotMemoryCandidateResponse(
          candidate.id(),
          candidate.workspaceId(),
          candidate.label(),
          candidate.candidateType(),
          candidate.title(),
          candidate.summary(),
          candidate.body(),
          candidate.confidence(),
          candidate.importance(),
          candidate.status(),
          candidate.sourceRefIds(),
          candidate.relatedEntityIds(),
          candidate.proposedBy(),
          candidate.reviewedAt(),
          candidate.reviewedByUserId(),
          candidate.rejectionReason(),
          candidate.expiresAt(),
          candidate.metadata(),
          candidate.createdAt(),
          candidate.updatedAt());
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record SnapshotMemoryResponse(
      UUID id,
      UUID workspaceId,
      @Schema(nullable = true) String label,
      String memoryType,
      String title,
      @Schema(nullable = true) String summary,
      @Schema(nullable = true) String body,
      @Schema(implementation = ConfirmedMemoryStatus.class) String status,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<UUID> sourceRefIds,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<UUID> relatedEntityIds,
      @Schema(nullable = true) UUID createdFromCandidateId,
      @Schema(nullable = true) UUID confirmedByUserId,
      @Schema(nullable = true) Instant confirmedAt,
      @Schema(nullable = true) Instant validFrom,
      @Schema(nullable = true) Instant validUntil,
      @Schema(nullable = true) Instant invalidatedAt,
      @Schema(nullable = true) UUID invalidatedByUserId,
      @Schema(nullable = true) String invalidationReason,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Object> metadata,
      Instant createdAt,
      Instant updatedAt) {
    public static SnapshotMemoryResponse from(ConfirmedMemoryDetail memory) {
      return new SnapshotMemoryResponse(
          memory.id(),
          memory.workspaceId(),
          memory.label(),
          memory.memoryType(),
          memory.title(),
          memory.summary(),
          memory.body(),
          memory.status(),
          memory.sourceRefIds(),
          memory.relatedEntityIds(),
          memory.createdFromCandidateId(),
          memory.confirmedByUserId(),
          memory.confirmedAt(),
          memory.validFrom(),
          memory.validUntil(),
          memory.invalidatedAt(),
          memory.invalidatedByUserId(),
          memory.invalidationReason(),
          memory.metadata(),
          memory.createdAt(),
          memory.updatedAt());
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record SnapshotSourceRefResponse(
      UUID id,
      UUID workspaceId,
      String sourceType,
      String sourceObjectType,
      String sourceObjectId,
      @Schema(nullable = true) String sourceUrl,
      @Schema(nullable = true) String title,
      @Schema(nullable = true) String snippet,
      @Schema(nullable = true) String authorName,
      @Schema(nullable = true) String authorEmail,
      @Schema(nullable = true) Instant sourceCreatedAt,
      String visibility,
      @Schema(nullable = true) String permissionKey,
      @Schema(nullable = true) UUID verifiedByUserId,
      @Schema(nullable = true) Instant verifiedAt,
      Instant createdAt,
      Instant updatedAt) {
    public static SnapshotSourceRefResponse from(LegacySourceRefDetail source) {
      return new SnapshotSourceRefResponse(
          source.id(),
          source.workspaceId(),
          source.sourceType(),
          source.sourceObjectType(),
          source.sourceObjectId(),
          source.sourceUrl(),
          source.title(),
          source.snippet(),
          source.authorName(),
          source.authorEmail(),
          source.sourceCreatedAt(),
          source.visibility(),
          source.permissionKey(),
          source.verifiedByUserId(),
          source.verifiedAt(),
          source.createdAt(),
          source.updatedAt());
    }
  }

  public record SnapshotTaskContextResponse(
      UUID taskId,
      List<SnapshotMemoryResponse> memories,
      List<SnapshotSourceRefResponse> sourceRefs) {}

  public record SnapshotProjectContextResponse(
      UUID projectId,
      @ArraySchema(arraySchema = @Schema(description = "연결된 메모리. 처음 연결한 시각 내림차순이며 삭제된 메모리는 제외합니다."))
          List<SnapshotMemoryResponse> memories) {}

  public record SnapshotMilestoneContextResponse(
      UUID milestoneId,
      @ArraySchema(
              arraySchema =
                  @Schema(
                      description =
                          "관련 프로젝트 식별자. 처음 연결한 시각 내림차순이며 삭제된 프로젝트는 제외합니다. 마일스톤이 속한 프로젝트와는 별개입니다."),
              schema = @Schema(format = "uuid"))
          List<UUID> relatedProjectIds,
      @ArraySchema(
              arraySchema = @Schema(description = "근거로 연결된 메모리. 처음 연결한 시각 내림차순이며 삭제된 메모리는 제외합니다."))
          List<SnapshotMemoryResponse> memories,
      @ArraySchema(
              arraySchema =
                  @Schema(
                      description = "근거로 연결된 source-ref. 처음 연결한 시각 내림차순이며 삭제된 source-ref는 제외합니다."))
          List<SnapshotSourceRefResponse> sourceRefs) {}
}
