package works.momens.server.web.task;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.task.CreateTaskCommand;
import works.momens.server.project.task.PatchTaskCommand;
import works.momens.server.project.task.TaskErrorCode;
import works.momens.server.project.task.TaskOrigin;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.TaskWriter;
import works.momens.server.signal.SignalReader;
import works.momens.server.web.WorkspaceAccessChecker;
import works.momens.server.web.task.dto.response.WebTaskResponse;
import works.momens.server.workspace.membership.WorkspaceRole;

@Service
@RequiredArgsConstructor
class TaskWriteService {
  private final TaskWriter taskWriter;
  private final TaskReader taskReader;
  private final ProjectReader projectReader;
  private final WorkspaceAccessChecker workspaceAccessChecker;
  private final SignalReader signalReader;

  @Transactional
  WebTaskResponse create(
      UUID projectId,
      UUID userId,
      String title,
      String description,
      TaskStatus status,
      UUID milestoneId,
      TaskPriority priority,
      List<TaskRole> roles,
      UUID assigneeId,
      LocalDate dueDate) {
    UUID workspaceId = requireProject(projectId);
    requireMember(workspaceId, userId);
    if (title == null || title.isBlank()) {
      throw FieldValidationException.forField("title");
    }
    TaskSnapshot task =
        taskWriter.create(
            new CreateTaskCommand(
                projectId,
                workspaceId,
                title,
                description == null || description.isEmpty() ? null : description,
                status == null ? TaskStatus.BACKLOG : status,
                roles == null ? null : Set.copyOf(roles),
                priority,
                milestoneId,
                assigneeId,
                dueDate,
                TaskOrigin.MANUAL,
                null,
                userId));
    // 웹에서 만든 작업은 항상 직접 만든 작업이라 Signal이 없습니다.
    return WebTaskResponse.from(task, null);
  }

  @Transactional
  WebTaskResponse update(
      UUID taskId,
      UUID userId,
      String title,
      boolean titleSet,
      String description,
      boolean descriptionSet,
      TaskStatus status,
      boolean statusSet,
      TaskPriority priority,
      boolean prioritySet,
      List<TaskRole> roles,
      boolean rolesSet,
      UUID milestoneId,
      boolean milestoneSet,
      UUID assigneeId,
      boolean assigneeSet,
      List<UUID> collaboratorIds,
      boolean collaboratorsSet,
      LocalDate dueDate,
      boolean dueDateSet,
      Long version) {
    requireTaskMember(taskId, userId);
    if (titleSet && title == null) {
      throw FieldValidationException.forField("title");
    }
    if (statusSet && status == null) {
      throw FieldValidationException.forField("status");
    }
    if (prioritySet && priority == null) {
      throw FieldValidationException.forField("priority");
    }
    if (rolesSet && roles == null) {
      throw FieldValidationException.forField("roles");
    }
    if (collaboratorsSet && collaboratorIds == null) {
      throw FieldValidationException.forField("collaborator_ids");
    }
    boolean effectiveTitleSet = titleSet && !title.isEmpty();
    TaskSnapshot task =
        taskWriter.patch(
            new PatchTaskCommand(
                taskId,
                title,
                effectiveTitleSet,
                description,
                descriptionSet,
                status,
                statusSet,
                priority,
                prioritySet,
                rolesSet ? Set.copyOf(roles) : null,
                rolesSet,
                milestoneId,
                milestoneSet,
                assigneeId,
                assigneeSet,
                collaboratorsSet ? Set.copyOf(collaboratorIds) : null,
                collaboratorsSet,
                dueDate,
                dueDateSet,
                version));
    return WebTaskResponse.from(
        task,
        task.originSignalId() == null
            ? null
            : signalReader.findLive(task.originSignalId()).orElse(null));
  }

  @Transactional
  void delete(UUID taskId, UUID userId, Long version) {
    requireTaskMember(taskId, userId);
    taskWriter.delete(taskId, version);
  }

  private UUID requireProject(UUID projectId) {
    return projectReader
        .workspaceIdOf(projectId)
        .orElseThrow(() -> new BusinessException(ProjectErrorCode.PROJECT_NOT_FOUND));
  }

  private void requireTaskMember(UUID taskId, UUID userId) {
    UUID workspaceId =
        taskReader
            .findScope(taskId)
            .orElseThrow(() -> new BusinessException(TaskErrorCode.TASK_NOT_FOUND))
            .workspaceId();
    requireMember(workspaceId, userId);
  }

  private void requireMember(UUID workspaceId, UUID userId) {
    workspaceAccessChecker.requireRoleAtLeast(workspaceId, userId, WorkspaceRole.MEMBER);
  }
}
