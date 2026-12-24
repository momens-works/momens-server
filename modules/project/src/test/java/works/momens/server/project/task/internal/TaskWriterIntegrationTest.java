package works.momens.server.project.task.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.outbox.OutboxAppender;
import works.momens.server.project.ProjectSeedSql;
import works.momens.server.project.blocker.BlockerWriter;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.mention.MentionedMemberValidator;
import works.momens.server.project.milestone.MilestoneDirectory;
import works.momens.server.project.task.CreateTaskCommand;
import works.momens.server.project.task.TaskDetail;
import works.momens.server.project.task.TaskErrorCode;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskScope;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.TaskWriter;
import works.momens.server.project.task.UpdateTaskCommand;
import works.momens.server.project.task.UpdateTaskCommand.ChecklistItemEdit;
import works.momens.server.workspace.label.LabelAllocator;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

/**
 * task 수정 public API 검증.
 *
 * <p>실제 PostgreSQL(Testcontainers) 환경에서 본문 수정, 담당자 비우기, 완료기준 전체 교체(완료 상태 배치 갱신, 순서, 빠진 항목 삭제, 없는 id
 * 거부), 즉시 토글, 민수 산출물 보존, 없는 대상 처리까지 확인합니다. workspaces/users/projects는 다른 모듈 소유 테이블이라 FK 대상 행만 네이티브
 * SQL로 만듭니다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
  JpaAuditingConfig.class,
  TaskWriterImpl.class,
  TaskReaderImpl.class,
  MentionedMemberValidator.class
})
class TaskWriterIntegrationTest extends AbstractPostgresIntegrationTest {

  @MockitoBean private ProjectReader projectReader;
  @MockitoBean private MilestoneDirectory milestoneDirectory;
  @MockitoBean private WorkspaceMembershipReader workspaceMembershipReader;
  @MockitoBean private LabelAllocator labelAllocator;
  @MockitoBean private OutboxAppender outboxAppender;
  @MockitoBean private BlockerWriter blockerWriter;

  @Autowired private TaskWriter taskWriter;
  @Autowired private TaskReader taskReader;
  @Autowired private TaskRepository taskRepository;
  @Autowired private TestEntityManager entityManager;

  @BeforeEach
  void allowAssigneeReference() {
    when(workspaceMembershipReader.roleOf(any(), any()))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
  }

  @Test
  @DisplayName("수정하면 제목·역할·우선순위·상태·설명·담당자를 바꾼다")
  void updateReplacesEditableFields() {
    Fixture fixture = newTask();
    UUID assigneeId = ProjectSeedSql.insertUser(entityManager, "assignee@momens.works");

    TaskDetail updated =
        taskWriter.update(
            command(
                fixture.taskId(),
                "제목 수정",
                TaskRole.BACKEND,
                assigneeId,
                TaskPriority.HIGH,
                TaskStatus.IN_PROGRESS,
                "수정한 목적",
                List.of()));

    assertThat(updated.title()).isEqualTo("제목 수정");
    assertThat(updated.roles()).containsExactly("backend");
    assertThat(updated.priority()).isEqualTo("high");
    assertThat(updated.status()).isEqualTo("in_progress");
    assertThat(updated.description()).isEqualTo("수정한 목적");
    assertThat(updated.assigneeId()).isEqualTo(assigneeId);
  }

  @Test
  @DisplayName("역할을 추가해도 유지되는 역할 행은 다시 만들지 않는다")
  void updateAddsRoleWithoutRecreatingKeptRole() {
    Fixture fixture = newTask();
    entityManager
        .getEntityManager()
        .createNativeQuery(
            "UPDATE task_roles SET created_at = '2026-11-10T00:00:00Z' WHERE task_id = ?1")
        .setParameter(1, fixture.taskId())
        .executeUpdate();
    entityManager.clear();

    TaskDetail updated =
        taskWriter.update(
            new UpdateTaskCommand(
                fixture.taskId(),
                "Role update",
                Set.of(TaskRole.BACKEND, TaskRole.PM),
                null,
                TaskPriority.MEDIUM,
                null,
                TaskStatus.TODO,
                null,
                List.of(),
                null));

    assertThat(updated.roles()).containsExactly("pm", "backend");
    Object keptRoleCreatedAt =
        entityManager
            .getEntityManager()
            .createNativeQuery(
                "SELECT created_at FROM task_roles WHERE task_id = ?1 AND role = 'pm'")
            .setParameter(1, fixture.taskId())
            .getSingleResult();
    assertThat(keptRoleCreatedAt).isEqualTo(Instant.parse("2026-11-10T00:00:00Z"));
  }

  @Test
  @DisplayName("워크스페이스를 떠난 담당자라도 바꾸지 않으면 수정을 허용한다")
  void updateAllowsUnchangedAssigneeWhoLeftWorkspace() {
    Fixture fixture = newTask();
    UUID assigneeId = ProjectSeedSql.insertUser(entityManager, "former-assignee@momens.works");
    entityManager
        .getEntityManager()
        .createNativeQuery("UPDATE tasks SET assignee_id = ?1 WHERE id = ?2")
        .setParameter(1, assigneeId)
        .setParameter(2, fixture.taskId())
        .executeUpdate();
    entityManager.clear();
    when(workspaceMembershipReader.roleOf(fixture.workspaceId(), assigneeId))
        .thenReturn(Optional.empty());

    TaskDetail updated =
        taskWriter.update(
            command(
                fixture.taskId(),
                "제목 수정",
                TaskRole.PM,
                assigneeId,
                TaskPriority.MEDIUM,
                TaskStatus.TODO,
                "수정한 목적",
                List.of()));

    assertThat(updated.title()).isEqualTo("제목 수정");
    assertThat(updated.assigneeId()).isEqualTo(assigneeId);
  }

  @Test
  @DisplayName("assignee_id가 null이면 담당자를 비운다")
  void updateClearsAssigneeWhenAssigneeIdIsNull() {
    Fixture fixture = newTask();
    UUID assigneeId = ProjectSeedSql.insertUser(entityManager, "clear@momens.works");
    taskWriter.update(
        command(
            fixture.taskId(),
            "제목",
            TaskRole.PM,
            assigneeId,
            TaskPriority.MEDIUM,
            TaskStatus.TODO,
            null,
            List.of()));

    TaskDetail cleared =
        taskWriter.update(
            command(
                fixture.taskId(),
                "제목",
                TaskRole.PM,
                null,
                TaskPriority.MEDIUM,
                TaskStatus.TODO,
                null,
                List.of()));

    assertThat(cleared.assigneeId()).isNull();
  }

  @Test
  @DisplayName("checklist를 요청한 순서와 완료 상태로 교체하고 빠진 항목은 삭제한다")
  void updateReplacesChecklistWithCompletedAndOrder() {
    Fixture fixture = newTask();
    TaskDetail seeded =
        taskWriter.update(
            command(
                fixture.taskId(),
                "제목",
                TaskRole.PM,
                null,
                TaskPriority.MEDIUM,
                TaskStatus.TODO,
                null,
                List.of(
                    new ChecklistItemEdit(null, "A", false),
                    new ChecklistItemEdit(null, "B", false),
                    new ChecklistItemEdit(null, "C", false))));
    UUID idA = seeded.checklistItems().get(0).id();
    UUID idB = seeded.checklistItems().get(1).id();

    // A는 그대로 두고, B는 제목과 완료 상태를 함께 바꾸고, C는 목록에서 빼고, D를 완료 상태로 새로 추가한다.
    taskWriter.update(
        command(
            fixture.taskId(),
            "제목",
            TaskRole.PM,
            null,
            TaskPriority.MEDIUM,
            TaskStatus.TODO,
            null,
            List.of(
                new ChecklistItemEdit(idA, "A", false),
                new ChecklistItemEdit(idB, "B 수정", true),
                new ChecklistItemEdit(null, "D", true))));
    entityManager.flush();
    entityManager.clear();

    TaskDetail reloaded = taskReader.findDetail(fixture.taskId()).orElseThrow();
    assertThat(reloaded.checklistItems())
        .extracting(TaskDetail.ChecklistItem::title)
        .containsExactly("A", "B 수정", "D");
    // 완료 상태는 배치가 보낸 값을 따른다. 기존 항목 B와 새로 추가한 D 모두 완료로 저장된다.
    assertThat(reloaded.checklistItems())
        .extracting(TaskDetail.ChecklistItem::completed)
        .containsExactly(false, true, true);
    assertThat(reloaded.checklistItems().get(0).id()).isEqualTo(idA);
    assertThat(reloaded.checklistItems().get(1).id()).isEqualTo(idB);
  }

  @Test
  @DisplayName("없는 checklist 항목 id로 수정하면 TASK_CHECKLIST_ITEM_NOT_FOUND로 거부한다")
  void updateRejectsUnknownChecklistItemId() {
    Fixture fixture = newTask();

    assertThatThrownBy(() ->
            taskWriter.update(
                command(
                    fixture.taskId(),
                    "제목",
                    TaskRole.PM,
                    null,
                    TaskPriority.MEDIUM,
                    TaskStatus.TODO,
                    null,
                    List.of(new ChecklistItemEdit(UUID.randomUUID(), "없는 항목", false)))))
        .isInstanceOf(BusinessException.class)
        .extracting(exception -> ((BusinessException) exception).getErrorCode())
        .isEqualTo(TaskErrorCode.TASK_CHECKLIST_ITEM_NOT_FOUND);
  }

  @Test
  @DisplayName("checklist 항목 id가 중복되면 COMMON_VALIDATION_FAILED로 거부한다")
  void updateRejectsDuplicateChecklistItemId() {
    Fixture fixture = newTask();
    TaskDetail seeded =
        taskWriter.update(
            command(
                fixture.taskId(),
                "제목",
                TaskRole.PM,
                null,
                TaskPriority.MEDIUM,
                TaskStatus.TODO,
                null,
                List.of(new ChecklistItemEdit(null, "A", false))));
    UUID idA = seeded.checklistItems().get(0).id();

    assertThatThrownBy(() ->
            taskWriter.update(
                command(
                    fixture.taskId(),
                    "제목",
                    TaskRole.PM,
                    null,
                    TaskPriority.MEDIUM,
                    TaskStatus.TODO,
                    null,
                    List.of(
                        new ChecklistItemEdit(idA, "A", false),
                        new ChecklistItemEdit(idA, "A 중복", true)))))
        .isInstanceOf(BusinessException.class)
        .extracting(exception -> ((BusinessException) exception).getErrorCode())
        .isEqualTo(CommonErrorCode.COMMON_VALIDATION_FAILED);
  }

  @Test
  @DisplayName("checklist 항목을 토글하면 완료 상태가 바뀐다")
  void toggleChecklistItemChangesCompleted() {
    Fixture fixture = newTask();
    TaskDetail seeded =
        taskWriter.update(
            command(
                fixture.taskId(),
                "제목",
                TaskRole.PM,
                null,
                TaskPriority.MEDIUM,
                TaskStatus.TODO,
                null,
                List.of(new ChecklistItemEdit(null, "완료기준", false))));
    UUID itemId = seeded.checklistItems().get(0).id();

    TaskDetail toggled = taskWriter.toggleChecklistItem(fixture.taskId(), itemId, true, null);

    assertThat(toggled.checklistItems().get(0).completed()).isTrue();
  }

  @Test
  @DisplayName("없는 checklist 항목을 토글하면 TASK_CHECKLIST_ITEM_NOT_FOUND로 거부한다")
  void toggleChecklistItemRejectsUnknownItem() {
    Fixture fixture = newTask();

    assertThatThrownBy(
            () -> taskWriter.toggleChecklistItem(fixture.taskId(), UUID.randomUUID(), true, null))
        .isInstanceOf(BusinessException.class)
        .extracting(exception -> ((BusinessException) exception).getErrorCode())
        .isEqualTo(TaskErrorCode.TASK_CHECKLIST_ITEM_NOT_FOUND);
  }

  @Test
  @DisplayName("없는 태스크를 수정하면 TASK_NOT_FOUND로 거부한다")
  void updateRejectsUnknownTask() {
    assertThatThrownBy(() ->
            taskWriter.update(
                command(
                    UUID.randomUUID(),
                    "제목",
                    TaskRole.PM,
                    null,
                    TaskPriority.MEDIUM,
                    TaskStatus.TODO,
                    null,
                    List.of())))
        .isInstanceOf(BusinessException.class)
        .extracting(exception -> ((BusinessException) exception).getErrorCode())
        .isEqualTo(TaskErrorCode.TASK_NOT_FOUND);
  }

  @Test
  @DisplayName("수정해도 열린질문과 다음행동은 유지한다")
  void updateKeepsMinsuFields() {
    Fixture fixture = newTask();
    // 민수 산출물은 수정 요청에 없고 이 서버가 쓰지 않는 값이라, 수정 화면이 저장해도 그대로 남아야 한다
    // (모바일 작업 수정 API의 OpenAPI 설명).
    UUID questionId = UUID.randomUUID();
    ProjectSeedSql.insertOpenQuestion(
        entityManager, questionId, fixture.taskId(), "권한 거부 시 대체 흐름을 둘지 검토 필요", 0);
    ProjectSeedSql.setNextAction(entityManager, fixture.taskId(), "권한 거부 흐름을 PM과 확정하세요.");

    taskWriter.update(
        command(
            fixture.taskId(),
            "제목 수정",
            TaskRole.BACKEND,
            null,
            TaskPriority.HIGH,
            TaskStatus.IN_PROGRESS,
            "수정한 목적",
            List.of(new ChecklistItemEdit(null, "새 완료기준", false))));

    TaskDetail detail = taskReader.findDetail(fixture.taskId()).orElseThrow();
    assertThat(detail.openQuestions())
        .extracting(TaskDetail.OpenQuestion::id)
        .containsExactly(questionId);
    assertThat(detail.nextAction()).isEqualTo("권한 거부 흐름을 PM과 확정하세요.");
  }

  @Test
  @DisplayName("범위 조회는 태스크의 범위를 반환하고 소프트 삭제되거나 없는 태스크는 빈 값을 반환한다")
  void findScopeReturnsScopeAndEmptyForSoftDeleted() {
    Fixture fixture = newTask();

    assertThat(taskReader.findScope(fixture.taskId()))
        .contains(new TaskScope(fixture.workspaceId(), fixture.projectId()));

    entityManager
        .getEntityManager()
        .createNativeQuery("UPDATE tasks SET deleted_at = NOW() WHERE id = ?1")
        .setParameter(1, fixture.taskId())
        .executeUpdate();
    entityManager.clear();

    assertThat(taskReader.findScope(fixture.taskId())).isEmpty();
    assertThat(taskReader.findScope(UUID.randomUUID())).isEmpty();
  }

  @Test
  @DisplayName("생성자가 아닌 사용자가 삭제하면 AUTH_FORBIDDEN으로 거부하고 태스크를 유지한다")
  void deleteAsCreatorRejectsOtherUser() {
    Fixture fixture = newTask();

    assertThatThrownBy(() -> taskWriter.deleteAsCreator(fixture.taskId(), UUID.randomUUID(), null))
        .isInstanceOf(BusinessException.class)
        .extracting(exception -> ((BusinessException) exception).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_FORBIDDEN);
    assertThat(taskReader.findDetail(fixture.taskId())).isPresent();
  }

  @Test
  @DisplayName("생성자만 복구할 수 있고 삭제 전 상태로 되살려 task.restored를 발행한다")
  void restoreAsCreatorKeepsDeletedStateAndPublishesRestored() {
    Fixture fixture = newTask();
    taskWriter.update(
        command(
            fixture.taskId(),
            "초기 제목",
            TaskRole.PM,
            null,
            TaskPriority.MEDIUM,
            TaskStatus.IN_PROGRESS,
            null,
            List.of(new ChecklistItemEdit(null, "완료기준", true))));
    taskWriter.deleteAsCreator(fixture.taskId(), fixture.creatorId(), null);
    entityManager.flush();
    entityManager.clear();
    assertThat(taskReader.findDetail(fixture.taskId())).isEmpty();
    assertThatThrownBy(() -> taskWriter.restoreAsCreator(fixture.taskId(), UUID.randomUUID()))
        .isInstanceOf(BusinessException.class)
        .extracting(exception -> ((BusinessException) exception).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_FORBIDDEN);

    taskWriter.restoreAsCreator(fixture.taskId(), fixture.creatorId());
    entityManager.flush();
    entityManager.clear();

    TaskDetail detail = taskReader.findDetail(fixture.taskId()).orElseThrow();
    assertThat(detail.status()).isEqualTo("in_progress");
    assertThat(detail.roles()).containsExactly("pm");
    assertThat(detail.creatorId()).isEqualTo(fixture.creatorId());
    assertThat(detail.checklistItems())
        .extracting(TaskDetail.ChecklistItem::title, TaskDetail.ChecklistItem::completed)
        .containsExactly(tuple("완료기준", true));
    verify(outboxAppender)
        .appendWithIdempotencyKey(
            eq(fixture.workspaceId()),
            eq("task"),
            eq(fixture.taskId().toString()),
            eq("task.restored"),
            eq(Map.of()),
            startsWith("task.restored:" + fixture.taskId() + ":"));
  }

  @Test
  @DisplayName("삭제되지 않은 태스크를 복구하면 아무것도 하지 않고 task.restored를 발행하지 않는다")
  void restoreAsCreatorIgnoresTaskNotDeleted() {
    Fixture fixture = newTask();

    taskWriter.restoreAsCreator(fixture.taskId(), fixture.creatorId());

    assertThat(taskReader.findDetail(fixture.taskId())).isPresent();
    verify(outboxAppender, never())
        .appendWithIdempotencyKey(any(), any(), any(), eq("task.restored"), any(), any());
  }

  private Fixture newTask() {
    UUID ownerId =
        ProjectSeedSql.insertUser(entityManager, "owner-" + UUID.randomUUID() + "@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "edit");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID creatorId = ownerId;
    UUID taskId =
        taskRepository
            .saveAndFlush(
                Task.create(
                    CreateTaskCommand.manual(
                        projectId,
                        workspaceId,
                        "초기 제목",
                        TaskStatus.TODO,
                        Set.of(TaskRole.PM),
                        TaskPriority.MEDIUM,
                        null,
                        creatorId),
                    null,
                    Set.of()))
            .getId();
    return new Fixture(workspaceId, projectId, taskId, creatorId);
  }

  private static UpdateTaskCommand command(
      UUID taskId,
      String title,
      TaskRole role,
      UUID assigneeId,
      TaskPriority priority,
      TaskStatus status,
      String purpose,
      List<ChecklistItemEdit> checklistItems) {
    return new UpdateTaskCommand(
        taskId,
        title,
        Set.of(role),
        assigneeId,
        priority,
        null,
        status,
        purpose,
        checklistItems,
        null);
  }

  private record Fixture(UUID workspaceId, UUID projectId, UUID taskId, UUID creatorId) {}
}
