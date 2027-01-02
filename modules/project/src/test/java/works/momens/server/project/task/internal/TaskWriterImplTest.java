package works.momens.server.project.task.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.outbox.OutboxAppender;
import works.momens.server.project.blocker.BlockerWriter;
import works.momens.server.project.mention.MentionedMemberValidator;
import works.momens.server.project.milestone.MilestoneDirectory;
import works.momens.server.project.task.CreateTaskCommand;
import works.momens.server.project.task.PatchTaskCommand;
import works.momens.server.project.task.TaskOrigin;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.UpdateTaskCommand;
import works.momens.server.workspace.label.LabelAllocator;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

@ExtendWith(MockitoExtension.class)
class TaskWriterImplTest {

  @Mock private TaskRepository taskRepository;
  @Mock private MilestoneDirectory milestoneDirectory;
  @Mock private WorkspaceMembershipReader workspaceMembershipReader;
  @Mock private LabelAllocator labelAllocator;
  @Mock private OutboxAppender outboxAppender;
  @Mock private MentionedMemberValidator mentionedMemberValidator;
  @Mock private BlockerWriter blockerWriter;
  @Mock private ProjectTaskStateRepository states;
  @Mock private ProjectLabelRepository labels;
  @InjectMocks private TaskWriterImpl taskWriter;

  @BeforeEach
  void seedStates() {
    Mockito.lenient()
        .when(states.findByProjectIdOrderByPositionAscIdAsc(any()))
        .thenAnswer(invocation ->
            Arrays.stream(TaskStatus.values())
                .map(status ->
                    new ProjectTaskState(
                        invocation.getArgument(0), status.value(), "#909090", status, 0))
                .toList());
  }

  @Test
  @DisplayName("생성하면 명령의 상태·우선순위·역할로 저장하고 task.created 이벤트를 발행한다")
  void createUsesCommandPolicyAndAppendsCreatedEvent() {
    UUID projectId = UUID.randomUUID();
    UUID workspaceId = UUID.randomUUID();
    when(labelAllocator.allocateMomLabel(workspaceId)).thenReturn("MOM-0001");

    TaskSnapshot created =
        taskWriter.create(
            CreateTaskCommand.manual(
                projectId,
                workspaceId,
                "권한 요청 점검",
                TaskStatus.BACKLOG,
                Set.of(TaskRole.BACKEND),
                TaskPriority.HIGH,
                null,
                UUID.randomUUID()));

    ArgumentCaptor<Task> captor = ArgumentCaptor.forClass(Task.class);
    verify(taskRepository).save(captor.capture());
    Task saved = captor.getValue();
    assertThat(saved.getStatus()).isEqualTo("backlog");
    assertThat(saved.getPriority()).isEqualTo("high");
    assertThat(saved.getRoles()).containsExactly(TaskRole.BACKEND);
    assertThat(created.id()).isEqualTo(saved.getId());

    Map<String, Object> payload = new HashMap<>();
    payload.put("origin_type", "manual");
    payload.put("origin_signal_id", null);
    verify(outboxAppender)
        .append(
            eq(workspaceId),
            eq("task"),
            eq(created.id().toString()),
            eq("task.created"),
            eq(payload));
  }

  @Test
  @DisplayName("signal에서 생성하면 상태와 origin을 유지하고 priority가 없으면 medium으로 저장한다")
  void createKeepsSignalStatusAndOriginAndDefaultsMissingPriority() {
    UUID projectId = UUID.randomUUID();
    UUID workspaceId = UUID.randomUUID();
    UUID signalId = UUID.randomUUID();
    when(labelAllocator.allocateMomLabel(workspaceId)).thenReturn("MOM-0002");

    TaskSnapshot created =
        taskWriter.create(
            CreateTaskCommand.fromSignal(
                projectId,
                workspaceId,
                "제목",
                TaskStatus.IN_PROGRESS,
                TaskRole.PM,
                null,
                signalId,
                UUID.randomUUID()));

    assertThat(created.status()).isEqualTo("in_progress");
    assertThat(created.priority()).isEqualTo("medium");
    verify(outboxAppender)
        .append(
            workspaceId,
            "task",
            created.id().toString(),
            "task.created",
            Map.of("origin_type", "signal", "origin_signal_id", signalId.toString()));
  }

  @Test
  @DisplayName("생성하면 설명·상태·마일스톤·담당자·마감일을 저장한다")
  void createStoresAllCanonicalFields() {
    UUID projectId = UUID.randomUUID();
    UUID workspaceId = UUID.randomUUID();
    UUID milestoneId = UUID.randomUUID();
    UUID assigneeId = UUID.randomUUID();
    LocalDate dueDate = LocalDate.of(2026, 8, 31);
    when(labelAllocator.allocateMomLabel(workspaceId)).thenReturn("MOM-0002");
    when(milestoneDirectory.existsInProject(milestoneId, projectId)).thenReturn(true);
    when(workspaceMembershipReader.roleOf(workspaceId, assigneeId))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));

    TaskSnapshot created =
        taskWriter.create(
            new CreateTaskCommand(
                projectId,
                workspaceId,
                "제목",
                "설명",
                TaskStatus.BACKLOG,
                null,
                TaskPriority.MEDIUM,
                milestoneId,
                assigneeId,
                dueDate,
                TaskOrigin.MANUAL,
                null,
                UUID.randomUUID()));

    assertThat(created.description()).isEqualTo("설명");
    assertThat(created.status()).isEqualTo("backlog");
    assertThat(created.milestoneId()).isEqualTo(milestoneId);
    assertThat(created.assigneeId()).isEqualTo(assigneeId);
    assertThat(created.dueDate()).isEqualTo(dueDate);
  }

  @Test
  @DisplayName("부분 수정은 지정한 필드만 반영한다")
  void patchAppliesOnlyFieldsMarkedAsSet() {
    UUID projectId = UUID.randomUUID();
    UUID workspaceId = UUID.randomUUID();
    Task task =
        Task.create(
            CreateTaskCommand.manual(
                projectId,
                workspaceId,
                "기존",
                TaskStatus.TODO,
                Set.of(TaskRole.PM),
                TaskPriority.HIGH,
                null,
                UUID.randomUUID()),
            "MOM-0003",
            Set.of());
    when(taskRepository.findForMutation(task.getId())).thenReturn(Optional.of(task));

    taskWriter.patch(
        new PatchTaskCommand(
            task.getId(),
            "새 제목",
            false,
            "설명",
            true,
            TaskStatus.DONE,
            true,
            TaskPriority.LOW,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null));

    assertThat(task.getTitle()).isEqualTo("기존");
    assertThat(task.getDescription()).isEqualTo("설명");
    assertThat(task.getStatus()).isEqualTo("done");
    assertThat(task.getPriority()).isEqualTo("high");
  }

  @Test
  @DisplayName("워크스페이스 멤버가 아닌 담당자로 바꾸면 COMMON_VALIDATION_FAILED로 거부한다")
  void updateRejectsChangedAssigneeWhoIsNotWorkspaceMember() {
    UUID projectId = UUID.randomUUID();
    UUID workspaceId = UUID.randomUUID();
    UUID assigneeId = UUID.randomUUID();
    Task task =
        Task.create(
            CreateTaskCommand.manual(
                projectId,
                workspaceId,
                "기존",
                TaskStatus.TODO,
                Set.of(TaskRole.PM),
                TaskPriority.HIGH,
                null,
                UUID.randomUUID()),
            "MOM-0004",
            Set.of());
    when(taskRepository.findForMutation(task.getId())).thenReturn(Optional.of(task));
    when(workspaceMembershipReader.roleOf(workspaceId, assigneeId)).thenReturn(Optional.empty());

    assertThatThrownBy(() ->
            taskWriter.update(
                new UpdateTaskCommand(
                    task.getId(),
                    "새 제목",
                    Set.of(TaskRole.PM),
                    assigneeId,
                    TaskPriority.HIGH,
                    null,
                    TaskStatus.TODO,
                    null,
                    List.of(),
                    null)))
        .isInstanceOf(BusinessException.class)
        .extracting(exception -> ((BusinessException) exception).getErrorCode())
        .isEqualTo(CommonErrorCode.COMMON_VALIDATION_FAILED);
  }

  @Test
  @DisplayName("서로 다른 수정은 각각 발행하고 동일 상태 재요청은 건너뛴다")
  void updateEmitsEachChangeAndSkipsRetryWithSameState() {
    Task task = newTask();
    when(taskRepository.findForMutation(task.getId())).thenReturn(Optional.of(task));

    taskWriter.update(updateCommand(task.getId(), "두 번째"));
    taskWriter.update(updateCommand(task.getId(), "세 번째"));
    taskWriter.update(updateCommand(task.getId(), "세 번째"));

    ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
    verify(outboxAppender, times(2))
        .appendWithIdempotencyKey(
            eq(task.getWorkspaceId()),
            eq("task"),
            eq(task.getId().toString()),
            eq("task.updated"),
            eq(Map.of()),
            keys.capture());
    assertThat(keys.getAllValues()).hasSize(2).doesNotHaveDuplicates();
    assertThat(keys.getAllValues())
        .allMatch(key -> key.startsWith("task.updated:" + task.getId() + ":"));
  }

  @Test
  @DisplayName("마일스톤·마감일 변경은 발행하고 값이 같으면 발행하지 않는다")
  void patchEmitsForMilestoneAndDueDateButNotForNoOp() {
    Task task = newTask();
    UUID milestoneId = UUID.randomUUID();
    when(taskRepository.findForMutation(task.getId())).thenReturn(Optional.of(task));
    when(milestoneDirectory.existsInProject(milestoneId, task.getProjectId())).thenReturn(true);

    taskWriter.patch(
        new PatchTaskCommand(
            task.getId(),
            "첫 번째",
            true,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null));
    verify(outboxAppender, never())
        .appendWithIdempotencyKey(
            eq(task.getWorkspaceId()),
            eq("task"),
            eq(task.getId().toString()),
            eq("task.updated"),
            eq(Map.of()),
            anyString());

    taskWriter.patch(
        new PatchTaskCommand(
            task.getId(),
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            milestoneId,
            true,
            null,
            false,
            null,
            false,
            null,
            false,
            null));
    taskWriter.patch(
        new PatchTaskCommand(
            task.getId(),
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            null,
            false,
            LocalDate.of(2026, 10, 3),
            true,
            null));
    verify(outboxAppender, times(2))
        .appendWithIdempotencyKey(
            eq(task.getWorkspaceId()),
            eq("task"),
            eq(task.getId().toString()),
            eq("task.updated"),
            eq(Map.of()),
            anyString());
  }

  @Test
  @DisplayName("역할만 바뀌어도 수정 이벤트를 발행한다")
  void updateEmitsWhenOnlyRoleChanges() {
    Task task = newTask();
    when(taskRepository.findForMutation(task.getId())).thenReturn(Optional.of(task));

    taskWriter.update(
        new UpdateTaskCommand(
            task.getId(),
            "첫 번째",
            Set.of(TaskRole.BACKEND),
            null,
            TaskPriority.HIGH,
            null,
            TaskStatus.TODO,
            null,
            List.of(),
            null));

    verify(outboxAppender)
        .appendWithIdempotencyKey(
            eq(task.getWorkspaceId()),
            eq("task"),
            eq(task.getId().toString()),
            eq("task.updated"),
            eq(Map.of()),
            anyString());
  }

  @Test
  @DisplayName("협업자만 바뀌면 협업자를 저장하고 수정 이벤트는 발행하지 않으며, 새로 추가되는 사용자만 멤버십을 검증한다")
  void patchStoresCollaboratorsWithoutEmittingAndValidatesOnlyNewOnes() {
    Task task = newTask();
    UUID kept = UUID.randomUUID();
    UUID added = UUID.randomUUID();
    when(taskRepository.findForMutation(task.getId())).thenReturn(Optional.of(task));
    taskWriter.patch(collaboratorsPatch(task, Set.of(kept)));

    TaskSnapshot snapshot = taskWriter.patch(collaboratorsPatch(task, Set.of(kept, added)));

    assertThat(snapshot.collaboratorIds()).containsExactlyInAnyOrder(kept, added);
    verify(mentionedMemberValidator)
        .requireMembers(task.getWorkspaceId(), Set.of(kept), "collaborator_ids");
    verify(mentionedMemberValidator)
        .requireMembers(task.getWorkspaceId(), Set.of(added), "collaborator_ids");
    verify(outboxAppender, never())
        .appendWithIdempotencyKey(any(), any(), any(), eq("task.updated"), any(), anyString());
  }

  @Test
  @DisplayName("삭제 이벤트를 한 번 발행하고 재삭제는 발행하지 않는다")
  void deleteEmitsOnceAndRetryCannotEmit() {
    Task task = newTask();
    when(taskRepository.findForMutation(task.getId()))
        .thenReturn(Optional.of(task), Optional.empty());

    taskWriter.delete(task.getId(), null);
    assertThatThrownBy(() -> taskWriter.delete(task.getId(), null))
        .isInstanceOf(BusinessException.class);

    verify(outboxAppender)
        .appendWithIdempotencyKey(
            eq(task.getWorkspaceId()),
            eq("task"),
            eq(task.getId().toString()),
            eq("task.deleted"),
            eq(Map.of()),
            startsWith("task.deleted:" + task.getId() + ":"));
  }

  private static PatchTaskCommand collaboratorsPatch(Task task, Set<UUID> collaboratorIds) {
    return new PatchTaskCommand(
        task.getId(),
        null,
        false,
        null,
        false,
        null,
        false,
        null,
        false,
        null,
        false,
        null,
        false,
        null,
        false,
        collaboratorIds,
        true,
        null,
        false,
        null);
  }

  private Task newTask() {
    return Task.create(
        CreateTaskCommand.manual(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "첫 번째",
            TaskStatus.TODO,
            Set.of(TaskRole.PM),
            TaskPriority.HIGH,
            null,
            UUID.randomUUID()),
        "MOM-0005",
        Set.of());
  }

  private UpdateTaskCommand updateCommand(UUID taskId, String title) {
    return new UpdateTaskCommand(
        taskId,
        title,
        Set.of(TaskRole.PM),
        null,
        TaskPriority.HIGH,
        null,
        TaskStatus.TODO,
        null,
        List.of(),
        null);
  }
}
