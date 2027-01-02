package works.momens.server.web.task;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.context.EntityRelationReader;
import works.momens.server.context.TaskContextLinks;
import works.momens.server.memory.ConfirmedMemoryDetail;
import works.momens.server.memory.ConfirmedMemoryReader;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.task.TaskErrorCode;
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.signal.SignalInbox;
import works.momens.server.signal.SignalReader;
import works.momens.server.source.LegacySourceRefDetail;
import works.momens.server.source.SourceRefReader;
import works.momens.server.web.WorkspaceAccessChecker;
import works.momens.server.web.task.dto.response.WebTaskListResponse;
import works.momens.server.web.task.dto.response.WebTaskResponse;
import works.momens.server.workspace.membership.WorkspaceRole;

@Service
@RequiredArgsConstructor
class TaskReadService {
  private final TaskReader taskReader;
  private final ProjectReader projectReader;
  private final EntityRelationReader entityRelationReader;
  private final ConfirmedMemoryReader confirmedMemoryReader;
  private final SourceRefReader sourceRefReader;
  private final WorkspaceAccessChecker workspaceAccessChecker;
  private final SignalReader signalReader;
  private final SignalInbox signalInbox;

  @Transactional(readOnly = true)
  public WebTaskListResponse list(UUID projectId, UUID userId) {
    UUID workspaceId =
        projectReader
            .workspaceIdOf(projectId)
            .orElseThrow(() ->
                new BusinessException(
                    ProjectErrorCode.PROJECT_NOT_FOUND,
                    Map.of("project_id", projectId.toString())));
    requireMember(workspaceId, userId);
    List<TaskSnapshot> tasks = taskReader.listSnapshotsByProjectId(projectId);
    Map<UUID, SignalReader.Snapshot> originSignalsById =
        signalReader
            .findLiveByIds(
                workspaceId,
                tasks.stream().map(TaskSnapshot::originSignalId).filter(Objects::nonNull).toList())
            .stream()
            .collect(Collectors.toMap(SignalReader.Snapshot::id, Function.identity()));
    return WebTaskListResponse.from(
        tasks,
        originSignalsById,
        signalInbox.counts(workspaceId, tasks.stream().map(TaskSnapshot::id).toList()));
  }

  @Transactional(readOnly = true)
  public WebTaskResponse get(UUID taskId, UUID userId) {
    TaskSnapshot task = requireReadableTask(taskId, userId);
    return WebTaskResponse.from(
        task,
        task.originSignalId() == null
            ? null
            : signalReader.findLive(task.originSignalId()).orElse(null),
        signalInbox.counts(task.workspaceId(), List.of(task.id())).getOrDefault(task.id(), 0L));
  }

  @Transactional(readOnly = true)
  public TaskContext context(UUID taskId, UUID userId) {
    TaskSnapshot task = requireReadableTask(taskId, userId);
    TaskContextLinks links =
        entityRelationReader.findTaskContextLinks(task.workspaceId(), task.id());
    return new TaskContext(
        task.id(),
        confirmedMemoryReader.findDetailsByIds(task.workspaceId(), links.memoryIds()),
        sourceRefReader.findLegacyDetailsByIds(task.workspaceId(), links.sourceRefIds()));
  }

  private TaskSnapshot requireReadableTask(UUID taskId, UUID userId) {
    TaskSnapshot task = requireTask(taskId);
    requireMember(task.workspaceId(), userId);
    return task;
  }

  private TaskSnapshot requireTask(UUID taskId) {
    return taskReader
        .findSnapshot(taskId)
        .orElseThrow(() ->
            new BusinessException(
                TaskErrorCode.TASK_NOT_FOUND, Map.of("task_id", taskId.toString())));
  }

  private void requireMember(UUID workspaceId, UUID userId) {
    workspaceAccessChecker.requireRoleAtLeast(workspaceId, userId, WorkspaceRole.MEMBER);
  }

  record TaskContext(
      UUID taskId, List<ConfirmedMemoryDetail> memories, List<LegacySourceRefDetail> sourceRefs) {}
}
