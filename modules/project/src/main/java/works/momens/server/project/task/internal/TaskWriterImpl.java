package works.momens.server.project.task.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.ExpectedVersion;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.outbox.OutboxAppender;
import works.momens.server.project.blocker.BlockerWriter;
import works.momens.server.project.mention.MentionParser;
import works.momens.server.project.mention.MentionedMemberValidator;
import works.momens.server.project.milestone.MilestoneDirectory;
import works.momens.server.project.task.CreateTaskCommand;
import works.momens.server.project.task.PatchTaskCommand;
import works.momens.server.project.task.TaskDetail;
import works.momens.server.project.task.TaskErrorCode;
import works.momens.server.project.task.TaskPolicy;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.TaskWriter;
import works.momens.server.project.task.UpdateTaskCommand;
import works.momens.server.workspace.label.LabelAllocator;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;

@Service
@RequiredArgsConstructor
class TaskWriterImpl implements TaskWriter {

  private static final String EVENT_TASK_CREATED = "task.created";
  private static final String EVENT_TASK_UPDATED = "task.updated";
  private static final String EVENT_TASK_DELETED = "task.deleted";
  private static final String EVENT_TASK_RESTORED = "task.restored";

  private final TaskRepository taskRepository;
  private final ProjectTaskStateRepository states;
  private final ProjectLabelRepository labels;
  private final MilestoneDirectory milestoneDirectory;
  private final WorkspaceMembershipReader workspaceMembershipReader;
  private final LabelAllocator labelAllocator;
  private final OutboxAppender outboxAppender;
  private final MentionedMemberValidator mentionedMemberValidator;
  private final BlockerWriter blockerWriter;

  @Override
  @Transactional
  public TaskSnapshot create(CreateTaskCommand command) {
    return create(command, null, null, null, false);
  }

  @Override
  @Transactional
  public TaskSnapshot create(
      CreateTaskCommand command,
      UUID stateId,
      List<UUID> labelIds,
      LocalDate startDate,
      boolean useDefault) {
    states.lockWorkflowForUse(command.projectId());
    validateReferences(
        command.workspaceId(), command.projectId(), command.milestoneId(), command.assigneeId());
    Set<UUID> mentions = MentionParser.extract(command.description(), "description");
    mentionedMemberValidator.requireMembers(command.workspaceId(), mentions, "description");
    String label = labelAllocator.allocateMomLabel(command.workspaceId());
    Task task = Task.create(command, label, mentions);
    move(task, stateId, useDefault, task.getStatus());
    if (stateId != null && !useDefault && !task.getStatus().equals(command.status().value()))
      throw FieldValidationException.forField("status");
    assignLabels(task, labelIds);
    task.schedule(startDate);
    taskRepository.save(task);
    appendCreatedEvent(task);
    taskRepository.flush();
    return TaskSnapshotMapper.toSnapshot(task);
  }

  @Override
  @Transactional
  public TaskDetail update(UpdateTaskCommand command) {
    Task task = findTask(command.taskId());
    ExpectedVersion.check(command.version(), task.getVersion());
    TaskRowFields before = TaskRowFields.from(task);
    // 모바일은 편집 상태 전체를 보내므로, 기존 담당자는 재검증하지 않고 새 담당자만 검증한다.
    if (!Objects.equals(task.getAssigneeId(), command.assigneeId())) {
      validateReferences(task.getWorkspaceId(), task.getProjectId(), null, command.assigneeId());
    }
    // 모바일 요청은 본문을 purpose 필드로 보냅니다. 담당자처럼 본문이 바뀐 경우에만 멘션을 다시 판정합니다.
    Set<UUID> mentions =
        Objects.equals(task.getDescription(), command.purpose())
            ? Set.copyOf(task.getMentionedUserIds())
            : extractMentions(task, command.purpose(), "purpose");
    if (!before.status().equals(command.status().value())) {
      states.lockWorkflowForUse(task.getProjectId());
      move(task, null, false, command.status().value());
    }
    task.update(
        command.title(),
        command.roles(),
        command.priority(),
        command.status(),
        command.purpose(),
        mentions,
        command.assigneeId(),
        command.dueDate());
    task.schedule(task.getStartDate());
    validateChecklistItemIds(task, command.checklistItems());
    task.replaceChecklist(command.checklistItems());
    appendUpdatedEventIfChanged(task, before);
    resolveBlockersIfClosed(task, before);
    taskRepository.flush();
    return TaskDetailMapper.toDetail(task);
  }

  @Override
  @Transactional
  public TaskSnapshot patch(PatchTaskCommand command) {
    return patch(command, null, null, null, false);
  }

  @Override
  @Transactional
  public TaskSnapshot patch(
      PatchTaskCommand command,
      UUID stateId,
      List<UUID> labelIds,
      LocalDate startDate,
      boolean startDateSet) {
    Task task = findTask(command.taskId());
    ExpectedVersion.check(command.version(), task.getVersion());
    TaskRowFields before = TaskRowFields.from(task);
    if (command.milestoneSet() || stateId != null || labelIds != null || command.statusSet())
      states.lockWorkflowForUse(task.getProjectId());
    if (command.milestoneSet() || command.assigneeSet()) {
      validateReferences(
          task.getWorkspaceId(),
          task.getProjectId(),
          command.milestoneSet() ? command.milestoneId() : null,
          command.assigneeSet() ? command.assigneeId() : null);
    }
    Set<UUID> mentions =
        command.descriptionSet()
            ? extractMentions(task, command.description(), "description")
            : null;
    if (command.collaboratorsSet()) {
      // 이미 저장된 협업자는 워크스페이스를 떠났더라도 남으므로, 목록 교체에서 새로 추가되는 사용자만 검증한다.
      mentionedMemberValidator.requireMembers(
          task.getWorkspaceId(),
          task.newCollaborators(command.collaboratorIds()),
          "collaborator_ids");
    }
    boolean changeState =
        stateId != null
            || (command.statusSet() && !command.status().value().equals(task.getStatus()));

    if (changeState)
      move(task, stateId, false, command.statusSet() ? command.status().value() : task.getStatus());
    assignLabels(task, labelIds);
    if (stateId != null
        && command.statusSet()
        && !task.getStatus().equals(command.status().value()))
      throw FieldValidationException.forField("status");
    task.patch(
        command.title(),
        command.titleSet(),
        command.description(),
        mentions,
        command.descriptionSet(),
        command.status(),
        command.statusSet(),
        command.priority(),
        command.prioritySet(),
        command.roles(),
        command.rolesSet(),
        command.milestoneId(),
        command.milestoneSet(),
        command.assigneeId(),
        command.assigneeSet(),
        command.collaboratorIds(),
        command.collaboratorsSet(),
        command.dueDate(),
        command.dueDateSet());
    task.schedule(startDateSet ? startDate : task.getStartDate());
    appendUpdatedEventIfChanged(task, before);
    resolveBlockersIfClosed(task, before);
    taskRepository.flush();
    return TaskSnapshotMapper.toSnapshot(task);
  }

  @Override
  @Transactional
  public TaskDetail toggleChecklistItem(UUID taskId, UUID itemId, boolean completed, Long version) {
    Task task = findTask(taskId);
    ExpectedVersion.check(version, task.getVersion());
    TaskChecklistItem item =
        task.getChecklistItems().stream()
            .filter(candidate -> candidate.getId().equals(itemId))
            .findFirst()
            .orElseThrow(() ->
                new BusinessException(
                    TaskErrorCode.TASK_CHECKLIST_ITEM_NOT_FOUND,
                    Map.of("checklist_item_id", itemId.toString())));
    if (item.isCompleted() != completed) {
      item.changeCompleted(completed);
      task.checklistChanged();
    }
    taskRepository.flush();
    return TaskDetailMapper.toDetail(task);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void markContextChanged(UUID taskId) {
    taskRepository.touchUpdatedAt(taskId, Instant.now());
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void recordAssigneeDeleted(UUID userId) {
    taskRepository
        .findEventTargetsByAssigneeId(userId)
        .forEach(task -> appendUpdatedEvent(task.workspaceId(), task.taskId()));
  }

  @Override
  @Transactional
  public void delete(UUID taskId, Long version) {
    softDelete(findTask(taskId), version);
  }

  @Override
  @Transactional
  public void deleteAsCreator(UUID taskId, UUID userId, Long version) {
    Task task = findTask(taskId);
    requireCreator(task, userId);
    softDelete(task, version);
  }

  @Override
  @Transactional
  public void restoreAsCreator(UUID taskId, UUID userId) {
    Task task =
        taskRepository
            .findById(taskId)
            .orElseThrow(() ->
                new BusinessException(
                    TaskErrorCode.TASK_NOT_FOUND, Map.of("task_id", taskId.toString())));
    requireCreator(task, userId);
    if (!task.isDeleted()) {
      return;
    }
    if (task.getStateId() == null) {
      states.lockWorkflowForUse(task.getProjectId());
      move(task, null, false, task.getStatus());
    }
    task.restore();
    outboxAppender.appendWithIdempotencyKey(
        task.getWorkspaceId(),
        "task",
        taskId.toString(),
        EVENT_TASK_RESTORED,
        Map.of(),
        EVENT_TASK_RESTORED + ":" + taskId + ":" + UUID.randomUUID());
  }

  private void softDelete(Task task, Long version) {
    ExpectedVersion.check(version, task.getVersion());
    task.delete();
    String taskId = task.getId().toString();
    outboxAppender.appendWithIdempotencyKey(
        task.getWorkspaceId(),
        "task",
        taskId,
        EVENT_TASK_DELETED,
        Map.of(),
        EVENT_TASK_DELETED + ":" + taskId + ":" + UUID.randomUUID());
  }

  private static void requireCreator(Task task, UUID userId) {
    if (!TaskPolicy.canDelete(task.getCreatorId(), userId)) {
      throw new BusinessException(
          CommonErrorCode.AUTH_FORBIDDEN, Map.of("task_id", task.getId().toString()));
    }
  }

  private void move(Task task, UUID stateId, boolean useDefault, String status) {
    List<ProjectTaskState> choices =
        states.findByProjectIdOrderByPositionAscIdAsc(task.getProjectId());
    ProjectTaskState state =
        choices.stream()
            .filter(candidate -> {
              if (stateId != null) {
                return candidate.getId().equals(stateId);
              }
              if (useDefault) {
                return candidate.isDefaultState();
              }
              return candidate.getStatus().equals(status);
            })
            .max(Comparator.comparing(ProjectTaskState::isDefaultState))
            .orElseThrow(() -> FieldValidationException.forField("state_id"));
    task.moveTo(state);
  }

  private void assignLabels(Task task, List<UUID> labelIds) {
    if (labelIds == null) return;
    if (!labelIds.isEmpty()
        && labels.countByProjectIdAndIdIn(task.getProjectId(), labelIds) != labelIds.size()) {
      throw FieldValidationException.forField("label_ids");
    }
    task.assignLabels(Set.copyOf(labelIds));
  }

  private void validateReferences(
      UUID workspaceId, UUID projectId, UUID milestoneId, UUID assigneeId) {
    if (milestoneId != null && !milestoneDirectory.existsInProject(milestoneId, projectId)) {
      throw FieldValidationException.forField("milestone_id");
    }
    if (assigneeId != null && workspaceMembershipReader.roleOf(workspaceId, assigneeId).isEmpty()) {
      throw FieldValidationException.forField("assignee_id");
    }
  }

  /**
   * 본문의 멘션을 추출하고 새로 추가되는 사용자만 멤버십을 검증합니다. 이미 관계가 저장된 사용자는 그 뒤 워크스페이스를 떠났더라도 본문에 남아 있을 수 있으므로 다시
   * 검증하지 않습니다.
   */
  private Set<UUID> extractMentions(Task task, String description, String field) {
    Set<UUID> mentions = MentionParser.extract(description, field);
    mentionedMemberValidator.requireMembers(
        task.getWorkspaceId(), task.newMentions(mentions), field);
    return mentions;
  }

  private void validateChecklistItemIds(
      Task task, List<UpdateTaskCommand.ChecklistItemEdit> edits) {
    Set<UUID> existingIds =
        task.getChecklistItems().stream().map(TaskChecklistItem::getId).collect(Collectors.toSet());
    Set<UUID> seenIds = new HashSet<>();
    for (UpdateTaskCommand.ChecklistItemEdit edit : edits) {
      if (edit.id() == null) {
        continue;
      }
      if (!existingIds.contains(edit.id())) {
        throw new BusinessException(
            TaskErrorCode.TASK_CHECKLIST_ITEM_NOT_FOUND,
            Map.of("checklist_item_id", edit.id().toString()));
      }
      if (!seenIds.add(edit.id())) {
        throw FieldValidationException.forField("checklist_items");
      }
    }
  }

  private Task findTask(UUID taskId) {
    return taskRepository
        .findForMutation(taskId)
        .orElseThrow(() ->
            new BusinessException(
                TaskErrorCode.TASK_NOT_FOUND, Map.of("task_id", taskId.toString())));
  }

  private void appendCreatedEvent(Task task) {
    Map<String, Object> payload = new HashMap<>();
    payload.put("origin_type", task.getOriginType());
    payload.put(
        "origin_signal_id",
        task.getOriginSignalId() == null ? null : task.getOriginSignalId().toString());
    outboxAppender.append(
        task.getWorkspaceId(), "task", task.getId().toString(), EVENT_TASK_CREATED, payload);
  }

  private void appendUpdatedEventIfChanged(Task task, TaskRowFields before) {
    if (before.equals(TaskRowFields.from(task))) {
      return;
    }
    appendUpdatedEvent(task.getWorkspaceId(), task.getId());
  }

  private void appendUpdatedEvent(UUID workspaceId, UUID taskId) {
    outboxAppender.appendWithIdempotencyKey(
        workspaceId,
        "task",
        taskId.toString(),
        EVENT_TASK_UPDATED,
        Map.of(),
        EVENT_TASK_UPDATED + ":" + taskId + ":" + UUID.randomUUID());
  }

  private void resolveBlockersIfClosed(Task task, TaskRowFields before) {
    boolean closed = TaskStatus.from(task.getStatus()).filter(TaskStatus::isClosed).isPresent();
    if (closed && !task.getStatus().equals(before.status())) {
      blockerWriter.resolveActiveForTask(task.getWorkspaceId(), task.getId());
    }
  }

  private record TaskRowFields(
      String title,
      String description,
      String status,
      String priority,
      Set<TaskRole> roles,
      UUID milestoneId,
      UUID assigneeId,
      LocalDate dueDate,
      LocalDate startDate,
      UUID stateId,
      Set<UUID> labelIds) {
    static TaskRowFields from(Task task) {
      return new TaskRowFields(
          task.getTitle(),
          task.getDescription(),
          task.getStatus(),
          task.getPriority(),
          Set.copyOf(task.getRoles()),
          task.getMilestoneId(),
          task.getAssigneeId(),
          task.getDueDate(),
          task.getStartDate(),
          task.getStateId(),
          Set.copyOf(task.getLabelIds()));
    }
  }
}
