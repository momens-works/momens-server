package works.momens.server.web.task;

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
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.TaskWriter;
import works.momens.server.signal.SignalInbox;
import works.momens.server.signal.SignalReader;
import works.momens.server.web.WorkspaceAccessChecker;
import works.momens.server.web.task.dto.request.CreateWebTaskRequest;
import works.momens.server.web.task.dto.request.UpdateWebTaskRequest;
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
  private final SignalInbox signalInbox;

  @Transactional
  WebTaskResponse create(UUID projectId, UUID userId, CreateWebTaskRequest request) {
    UUID workspaceId = requireProject(projectId);
    requireMember(workspaceId, userId);
    if (request.title() == null || request.title().isBlank()) {
      throw FieldValidationException.forField("title");
    }
    TaskSnapshot task =
        taskWriter.create(
            new CreateTaskCommand(
                projectId,
                workspaceId,
                request.title(),
                request.description() == null || request.description().isEmpty()
                    ? null
                    : request.description(),
                request.status() == null ? TaskStatus.BACKLOG : request.status(),
                request.roles() == null ? null : Set.copyOf(request.roles()),
                request.priority(),
                request.milestoneId(),
                request.assigneeId(),
                request.dueDate(),
                TaskOrigin.MANUAL,
                null,
                userId),
            request.stateId(),
            request.labelIds(),
            request.startDate(),
            request.status() == null);
    // 웹에서 만든 작업은 항상 직접 만든 작업이라 Signal이 없습니다.
    return WebTaskResponse.from(task, null);
  }

  @Transactional
  WebTaskResponse update(UUID taskId, UUID userId, UpdateWebTaskRequest request) {
    requireTaskMember(taskId, userId);
    if (request.titleSet() && request.title() == null) {
      throw FieldValidationException.forField("title");
    }
    if (request.statusSet() && request.status() == null) {
      throw FieldValidationException.forField("status");
    }
    if (request.prioritySet() && request.priority() == null) {
      throw FieldValidationException.forField("priority");
    }
    if (request.rolesSet() && request.roles() == null) {
      throw FieldValidationException.forField("roles");
    }
    if (request.collaboratorIdsSet() && request.collaboratorIds() == null) {
      throw FieldValidationException.forField("collaborator_ids");
    }
    boolean effectiveTitleSet = request.titleSet() && !request.title().isEmpty();
    TaskSnapshot task =
        taskWriter.patch(
            new PatchTaskCommand(
                taskId,
                request.title(),
                effectiveTitleSet,
                request.description(),
                request.descriptionSet(),
                request.status(),
                request.statusSet(),
                request.priority(),
                request.prioritySet(),
                request.rolesSet() ? Set.copyOf(request.roles()) : null,
                request.rolesSet(),
                request.milestoneId(),
                request.milestoneIdSet(),
                request.assigneeId(),
                request.assigneeIdSet(),
                request.collaboratorIdsSet() ? Set.copyOf(request.collaboratorIds()) : null,
                request.collaboratorIdsSet(),
                request.dueDate(),
                request.dueDateSet(),
                request.version()),
            request.stateId(),
            request.labelIds(),
            request.startDate(),
            request.startDateSet());
    return WebTaskResponse.from(
        task,
        task.originSignalId() == null
            ? null
            : signalReader.findLive(task.originSignalId()).orElse(null),
        signalInbox.counts(task.workspaceId(), List.of(task.id())).getOrDefault(task.id(), 0L));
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
