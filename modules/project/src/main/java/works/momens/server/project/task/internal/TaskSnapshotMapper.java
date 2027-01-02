package works.momens.server.project.task.internal;

import works.momens.server.project.task.TaskSnapshot;

final class TaskSnapshotMapper {

  private TaskSnapshotMapper() {}

  static TaskSnapshot toSnapshot(Task task) {
    return new TaskSnapshot(
        task.getId(),
        task.getWorkspaceId(),
        task.getProjectId(),
        task.getMilestoneId(),
        task.getLabel(),
        task.getTitle(),
        task.getDescription(),
        task.getStatus(),
        task.getPriority(),
        task.roleValues(),
        task.getAssigneeId(),
        task.sortedCollaboratorIds(),
        task.getCreatorId(),
        task.getDueDate(),
        task.getCreatedAt(),
        task.getUpdatedAt(),
        task.getVersion(),
        task.getOriginType(),
        task.getOriginSignalId(),
        task.getStateId(),
        task.getLabelIds().stream().sorted().toList(),
        task.getStartDate());
  }
}
