package works.momens.server.project.task;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 태스크의 표면 중립적인 저장값 투영입니다. 각 표면이 필요한 응답 폭으로 매핑합니다.
 *
 * <p>{@code creatorId}는 태스크를 생성한 사용자입니다. 만든 사람이 저장되지 않은 태스크는 {@code null}입니다.
 */
public record TaskSnapshot(
    UUID id,
    UUID workspaceId,
    UUID projectId,
    UUID milestoneId,
    String label,
    String title,
    String description,
    String status,
    String priority,
    List<String> roles,
    UUID assigneeId,
    List<UUID> collaboratorIds,
    UUID creatorId,
    LocalDate dueDate,
    Instant createdAt,
    Instant updatedAt,
    long version,
    String originType,
    UUID originSignalId,
    UUID stateId,
    List<UUID> labelIds,
    LocalDate startDate) {
  public TaskSnapshot(
      UUID id,
      UUID workspaceId,
      UUID projectId,
      UUID milestoneId,
      String label,
      String title,
      String description,
      String status,
      String priority,
      List<String> roles,
      UUID assigneeId,
      List<UUID> collaboratorIds,
      UUID creatorId,
      LocalDate dueDate,
      Instant createdAt,
      Instant updatedAt,
      long version,
      String originType,
      UUID originSignalId) {
    this(
        id,
        workspaceId,
        projectId,
        milestoneId,
        label,
        title,
        description,
        status,
        priority,
        roles,
        assigneeId,
        collaboratorIds,
        creatorId,
        dueDate,
        createdAt,
        updatedAt,
        version,
        originType,
        originSignalId,
        null,
        List.of(),
        null);
  }
}
