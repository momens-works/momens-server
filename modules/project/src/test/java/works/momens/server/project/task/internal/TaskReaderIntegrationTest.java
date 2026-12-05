package works.momens.server.project.task.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.hibernate.Session;
import org.hibernate.SessionEventListener;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.project.ProjectSeedSql;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.task.BoardTask;
import works.momens.server.project.task.CreateTaskCommand;
import works.momens.server.project.task.TaskDetail;
import works.momens.server.project.task.TaskOrigin;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskScope;
import works.momens.server.project.task.TaskStatus;

/**
 * task 조회 public API 검증.
 *
 * <p>실제 PostgreSQL(Testcontainers) 환경에서 보드 조회(상태 필터, 소프트 삭제 제외, 생성 시각 내림차순 정렬)와 상세 조회(저장 필드,
 * checklist 순서, 민수 산출물, 빈 값)를 확인합니다. workspaces/users/projects는 다른 모듈 소유 테이블이라 FK 대상 행만 네이티브 SQL로
 * 만듭니다. 민수 산출물(열린질문, 다음행동)도 이 서버에 쓰기 경로가 없어 네이티브 SQL로 넣습니다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, TaskReaderImpl.class})
class TaskReaderIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final List<String> BOARD_STATUSES = List.of("todo", "in_progress", "done");

  @Autowired private TaskReader taskReader;
  @Autowired private TaskRepository taskRepository;
  @Autowired private TestEntityManager entityManager;
  @MockitoBean private ProjectReader projectReader;

  @Test
  @DisplayName("MCP 조회는 태스크의 워크스페이스에서만 찾고 삭제된 태스크는 숨긴다")
  void mcpLookupUsesTaskWorkspaceAndHidesDeletedTasks() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "mcp-reader@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "mcp-reader");
    UUID otherWorkspace = ProjectSeedSql.insertWorkspace(entityManager, "mcp-other");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID id =
        saveTask(
            workspaceId, projectId, "MCP task", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);
    entityManager
        .getEntityManager()
        .createNativeQuery("UPDATE tasks SET label = 'MOM-0991' WHERE id = ?1")
        .setParameter(1, id)
        .executeUpdate();
    entityManager.clear();
    assertThat(taskReader.findSnapshotInWorkspace(workspaceId, id)).isPresent();
    assertThat(taskReader.findSnapshotByLabel(workspaceId, "MOM-0991")).isPresent();
    assertThat(taskReader.findSnapshotInWorkspace(otherWorkspace, id)).isEmpty();
    assertThat(taskReader.findSnapshotByLabel(otherWorkspace, "MOM-0991")).isEmpty();
    softDelete(id);
    entityManager.clear();
    assertThat(taskReader.findSnapshotInWorkspace(workspaceId, id)).isEmpty();
    assertThat(taskReader.findSnapshotByLabel(workspaceId, "MOM-0991")).isEmpty();
  }

  @Test
  @DisplayName("보드 조회는 지정한 상태의 태스크만 반환한다")
  void listTasksByStatusReturnsOnlyGivenStatuses() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "board-owner@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "board");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);

    saveTask(workspaceId, projectId, "백로그", TaskStatus.BACKLOG, TaskPriority.MEDIUM, TaskRole.PM);
    saveTask(workspaceId, projectId, "투두", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);
    saveTask(
        workspaceId, projectId, "진행중", TaskStatus.IN_PROGRESS, TaskPriority.MEDIUM, TaskRole.PM);
    saveTask(workspaceId, projectId, "완료", TaskStatus.DONE, TaskPriority.MEDIUM, TaskRole.PM);
    saveTask(workspaceId, projectId, "취소", TaskStatus.CANCELLED, TaskPriority.MEDIUM, TaskRole.PM);

    List<BoardTask> board = taskReader.listTasksByStatus(projectId, BOARD_STATUSES);

    assertThat(board)
        .extracting(BoardTask::status)
        .containsExactlyInAnyOrder("todo", "in_progress", "done");
    assertThat(board).extracting(BoardTask::title).doesNotContain("백로그", "취소");
  }

  @Test
  @DisplayName("보드 조회는 소프트 삭제된 태스크와 다른 프로젝트의 태스크를 제외한다")
  void listTasksByStatusExcludesSoftDeletedAndOtherProjects() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "filter-owner@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "filter");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID otherProjectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);

    saveTask(workspaceId, projectId, "살아있음", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);
    UUID deleted =
        saveTask(workspaceId, projectId, "삭제됨", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);
    softDelete(deleted);
    saveTask(
        workspaceId, otherProjectId, "다른 프로젝트", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);

    List<BoardTask> board = taskReader.listTasksByStatus(projectId, BOARD_STATUSES);

    assertThat(board).extracting(BoardTask::title).containsExactly("살아있음");
  }

  @Test
  @DisplayName("보드 조회는 최신순으로 저장된 역할·담당자·마감일과 함께 반환한다")
  void listTasksByStatusReturnsNewestFirstWithStoredFields() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "order-owner@momens.works");
    UUID assigneeId = ProjectSeedSql.insertUser(entityManager, "order-assignee@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "order");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);

    UUID earlier =
        saveTask(
            workspaceId, projectId, "먼저", TaskStatus.TODO, TaskPriority.HIGH, TaskRole.BACKEND);
    UUID later =
        saveTask(
            workspaceId, projectId, "나중", TaskStatus.TODO, TaskPriority.HIGH, TaskRole.FRONTEND);
    // 두 태스크의 created_at이 같으면 id 보조 정렬로 순서가 흔들리므로, 생성 시각을 다르게 고정해 정렬을 결정적으로 만든다.
    setCreatedAt(earlier, "2026-07-06T00:00:00Z");
    setCreatedAt(later, "2026-07-06T00:00:01Z");
    setDetailColumns(earlier, null, assigneeId, "2026-09-25");

    List<BoardTask> board = taskReader.listTasksByStatus(projectId, BOARD_STATUSES);

    assertThat(board).extracting(BoardTask::title).containsExactly("나중", "먼저");
    assertThat(board.get(1).roles()).containsExactly("backend");
    assertThat(board.get(1).assigneeId()).isEqualTo(assigneeId);
    assertThat(board.get(1).dueDate()).isEqualTo(LocalDate.parse("2026-09-25"));
    assertThat(board.get(0).assigneeId()).isNull();
    assertThat(board.get(0).dueDate()).isNull();
  }

  @Test
  @DisplayName("보드 조회는 역할까지 쿼리 한 번으로 읽는다")
  void listTasksByStatusLoadsRolesInSingleQuery() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "roles-owner@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "roles");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID twoRoles =
        saveTask(
            workspaceId, projectId, "Two roles", TaskStatus.TODO, TaskPriority.HIGH, TaskRole.PM);
    saveTask(
        workspaceId, projectId, "One role", TaskStatus.TODO, TaskPriority.HIGH, TaskRole.FRONTEND);
    entityManager
        .getEntityManager()
        .createNativeQuery("INSERT INTO task_roles (task_id, role) VALUES (?1, 'backend')")
        .setParameter(1, twoRoles)
        .executeUpdate();
    entityManager.clear();
    AtomicInteger statements = new AtomicInteger();
    entityManager
        .getEntityManager()
        .unwrap(Session.class)
        .addEventListeners(
            new SessionEventListener() {
              @Override
              public void jdbcPrepareStatementEnd() {
                statements.incrementAndGet();
              }
            });

    List<BoardTask> board = taskReader.listTasksByStatus(projectId, BOARD_STATUSES);

    assertThat(statements).hasValue(1);
    assertThat(board)
        .filteredOn(task -> task.id().equals(twoRoles))
        .singleElement()
        .extracting(BoardTask::roles)
        .isEqualTo(List.of("pm", "backend"));
  }

  @Test
  @DisplayName("상세 조회는 저장된 필드와 position 순서의 checklist를 반환한다")
  void findDetailReturnsStoredFieldsAndChecklistInPositionOrder() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "gildong@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "detail");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID assigneeId = ProjectSeedSql.insertUser(entityManager, "cheolsu@momens.works");

    UUID taskId =
        saveTask(
            workspaceId,
            projectId,
            "1차 와이어프레임",
            TaskStatus.TODO,
            TaskPriority.URGENT,
            TaskRole.BACKEND);
    setDetailColumns(taskId, "이번 범위의 화면 흐름을 정리한다", assigneeId, "2026-09-25");
    // position 역순으로 넣어 조회 순서가 삽입 순서가 아니라 position 기준임을 확인한다.
    insertChecklistItem(taskId, "두 번째 완료기준", true, 1);
    insertChecklistItem(taskId, "첫 번째 완료기준", false, 0);

    TaskDetail detail = taskReader.findDetail(taskId).orElseThrow();

    assertThat(detail.projectId()).isEqualTo(projectId);
    assertThat(detail.workspaceId()).isEqualTo(workspaceId);
    assertThat(detail.title()).isEqualTo("1차 와이어프레임");
    assertThat(detail.status()).isEqualTo("todo");
    assertThat(detail.priority()).isEqualTo("urgent");
    assertThat(detail.roles()).containsExactly("backend");
    assertThat(detail.assigneeId()).isEqualTo(assigneeId);
    assertThat(detail.dueDate()).isEqualTo(LocalDate.parse("2026-09-25"));
    assertThat(detail.description()).isEqualTo("이번 범위의 화면 흐름을 정리한다");
    assertThat(detail.checklistItems())
        .extracting(TaskDetail.ChecklistItem::title)
        .containsExactly("첫 번째 완료기준", "두 번째 완료기준");
    assertThat(detail.checklistItems())
        .extracting(TaskDetail.ChecklistItem::completed)
        .containsExactly(false, true);
  }

  @Test
  @DisplayName("checklist position이 0부터 시작하지 않거나 비어 있어도 실제 항목만 순서대로 반환한다")
  void findDetailReadsChecklistWithNonZeroBasedPositions() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "hole-owner@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "hole");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);

    UUID taskId =
        saveTask(
            workspaceId,
            projectId,
            "비연속 position 완료기준",
            TaskStatus.TODO,
            TaskPriority.MEDIUM,
            TaskRole.BACKEND);
    // 앱 외부에서 1-based·gap으로 들어온 데이터. @OrderColumn(리스트 인덱스=position)이면 빈 인덱스가
    // null 원소가 되어 매핑이 NPE로 죽지만, @OrderBy는 position 순서로 정렬만 하므로 실제 항목만
    // 순서대로 내려주는지 확인한다.
    insertChecklistItem(taskId, "뒤 항목", true, 3);
    insertChecklistItem(taskId, "앞 항목", false, 1);

    TaskDetail detail = taskReader.findDetail(taskId).orElseThrow();

    assertThat(detail.checklistItems())
        .extracting(TaskDetail.ChecklistItem::title)
        .containsExactly("앞 항목", "뒤 항목");
  }

  @Test
  @DisplayName("선택 필드가 없으면 상세 조회는 null이나 빈 목록을 반환한다")
  void findDetailReturnsEmptyValuesWhenOptionalFieldsAreMissing() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "empty-owner@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "empty");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID taskId =
        saveTask(workspaceId, projectId, "빈 상세", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);

    TaskDetail detail = taskReader.findDetail(taskId).orElseThrow();

    assertThat(detail.assigneeId()).isNull();
    assertThat(detail.description()).isNull();
    assertThat(detail.checklistItems()).isEmpty();
    assertThat(detail.openQuestions()).isEmpty();
    assertThat(detail.nextAction()).isNull();
  }

  @Test
  @DisplayName("상세 조회는 열린질문을 sort_order 순으로, 다음행동과 함께 반환한다")
  void findDetailReturnsMinsuFieldsInSortOrder() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "minsu-owner@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "minsu");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID taskId =
        saveTask(
            workspaceId, projectId, "민수 산출물", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);

    // 민수(MVP에서는 fixture)가 채우는 값이라 앱 쓰기 경로 없이 SQL로 넣는다. sort_order 역순으로 넣어
    // 조회 순서가 삽입 순서가 아니라 sort_order 기준임을 확인한다.
    insertOpenQuestion(taskId, UUID.randomUUID(), "권한 재요청 주기를 어떻게 정할지 미정", 1);
    insertOpenQuestion(taskId, UUID.randomUUID(), "권한 거부 시 대체 흐름을 둘지 검토 필요", 0);
    setNextAction(taskId, "권한 거부 흐름을 PM과 확정한 뒤 화면 카피를 수정하세요.");

    TaskDetail detail = taskReader.findDetail(taskId).orElseThrow();

    assertThat(detail.openQuestions())
        .extracting(TaskDetail.OpenQuestion::body)
        .containsExactly("권한 거부 시 대체 흐름을 둘지 검토 필요", "권한 재요청 주기를 어떻게 정할지 미정");
    assertThat(detail.nextAction()).isEqualTo("권한 거부 흐름을 PM과 확정한 뒤 화면 카피를 수정하세요.");
  }

  @Test
  @DisplayName("열린질문의 sort_order가 같으면 id 순으로 정렬한다")
  void findDetailOrdersOpenQuestionsByIdWhenSortOrderTies() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "tie-owner@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "tie");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID taskId =
        saveTask(
            workspaceId, projectId, "동률 열린질문", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);

    // sort_order는 DEFAULT 0이라 생산자가 순서를 안 주면 전부 0이 된다. 그때도 조회 순서가 흔들리지
    // 않도록 id로 보조 정렬하는지 확인한다(signal_evidence와 같은 이유).
    UUID larger = UUID.fromString("ffffffff-ffff-4fff-8fff-ffffffffffff");
    UUID smaller = UUID.fromString("00000000-0000-4000-8000-000000000001");
    insertOpenQuestion(taskId, larger, "나중 질문", 0);
    insertOpenQuestion(taskId, smaller, "먼저 질문", 0);

    TaskDetail detail = taskReader.findDetail(taskId).orElseThrow();

    assertThat(detail.openQuestions())
        .extracting(TaskDetail.OpenQuestion::id)
        .containsExactly(smaller, larger);
  }

  // 글자수는 생산 단계 계약이라 서버가 자르지 않고 CHECK가 막는다(ADR-0011, signal_evidence와 같은 방식). 생산자처럼
  // 네이티브 SQL로 넣으므로 Spring 예외 변환을 타지 않고 Hibernate 예외가 그대로 올라온다. 제약 위반은 트랜잭션을
  // abort시켜 뒤 쿼리가 전부 막히므로 두 필드를 한 테스트에 묶지 않는다.

  @Test
  @DisplayName("열린질문 본문이 50자를 넘으면 DB 제약이 저장을 거부한다")
  void openQuestionRejectsBodyOverTheProducedLengthContract() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "question-length@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "question-length");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID taskId =
        saveTask(
            workspaceId, projectId, "열린질문 글자수", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);

    assertThatThrownBy(() -> insertOpenQuestion(taskId, UUID.randomUUID(), "질".repeat(51), 0))
        .isInstanceOf(ConstraintViolationException.class);
  }

  @Test
  @DisplayName("다음행동이 100자를 넘으면 DB 제약이 저장을 거부한다")
  void nextActionRejectsValueOverTheProducedLengthContract() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "action-length@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "action-length");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID taskId =
        saveTask(
            workspaceId, projectId, "다음행동 글자수", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);

    assertThatThrownBy(() -> setNextAction(taskId, "행".repeat(101)))
        .isInstanceOf(ConstraintViolationException.class);
  }

  @Test
  @DisplayName("소프트 삭제되었거나 없는 태스크의 상세 조회는 빈 값을 반환한다")
  void findDetailReturnsEmptyForSoftDeletedOrUnknownTask() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "deleted-owner@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "deleted");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID deleted =
        saveTask(workspaceId, projectId, "삭제됨", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);
    softDelete(deleted);

    assertThat(taskReader.findDetail(deleted)).isEmpty();
    assertThat(taskReader.findDetail(UUID.randomUUID())).isEmpty();
  }

  @Test
  @DisplayName("범위 조회는 태스크의 워크스페이스와 프로젝트를 반환하고 삭제되거나 없는 태스크는 빈 값을 반환한다")
  void findScopeReturnsTaskOwnershipAndExcludesSoftDeletedTask() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "scope-owner@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "scope");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);
    UUID live =
        saveTask(
            workspaceId, projectId, "살아있는 태스크", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);
    UUID deleted =
        saveTask(
            workspaceId, projectId, "삭제된 태스크", TaskStatus.TODO, TaskPriority.MEDIUM, TaskRole.PM);
    softDelete(deleted);

    assertThat(taskReader.findScope(live)).contains(new TaskScope(workspaceId, projectId));
    assertThat(taskReader.findScope(deleted)).isEmpty();
    assertThat(taskReader.findScope(UUID.randomUUID())).isEmpty();
  }

  @Test
  @DisplayName("role이 없는 태스크도 보드와 상세에서 빈 roles로 조회된다")
  void nullRoleTaskIsReadableOnBoardAndDetail() {
    UUID ownerId = ProjectSeedSql.insertUser(entityManager, "web-owner@momens.works");
    UUID workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "web");
    UUID projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, ownerId);

    // 웹에서 만든 태스크는 role 없이 저장된다. NOT NULL 제거로 role=null 저장이 CHECK를 통과하는지,
    // 보드와 상세 조회가 role=null을 문제없이 내려주는지 확인한다.
    UUID taskId =
        saveTask(workspaceId, projectId, "웹 태스크", TaskStatus.TODO, TaskPriority.MEDIUM, null);

    List<BoardTask> board = taskReader.listTasksByStatus(projectId, BOARD_STATUSES);
    assertThat(board).extracting(BoardTask::title).containsExactly("웹 태스크");
    assertThat(board.getFirst().roles()).isEmpty();

    TaskDetail detail = taskReader.findDetail(taskId).orElseThrow();
    assertThat(detail.roles()).isEmpty();
  }

  private UUID saveTask(
      UUID workspaceId,
      UUID projectId,
      String title,
      TaskStatus status,
      TaskPriority priority,
      TaskRole role) {
    return taskRepository
        .saveAndFlush(
            Task.create(
                new CreateTaskCommand(
                    projectId,
                    workspaceId,
                    title,
                    null,
                    status,
                    role == null ? Set.of() : Set.of(role),
                    priority,
                    null,
                    null,
                    null,
                    TaskOrigin.MANUAL,
                    null,
                    ProjectSeedSql.insertUser(
                        entityManager, "creator-" + UUID.randomUUID() + "@momens.works")),
                null,
                Set.of()))
        .getId();
  }

  private void setDetailColumns(UUID taskId, String description, UUID assigneeId, String dueDate) {
    entityManager
        .getEntityManager()
        .createNativeQuery(
            "UPDATE tasks SET description = ?1, assignee_id = ?2, due_date = CAST(?3 AS DATE)"
                + " WHERE id = ?4")
        .setParameter(1, description)
        .setParameter(2, assigneeId)
        .setParameter(3, dueDate)
        .setParameter(4, taskId)
        .executeUpdate();
    entityManager.clear();
  }

  private void insertChecklistItem(UUID taskId, String title, boolean completed, int position) {
    entityManager
        .getEntityManager()
        .createNativeQuery(
            "INSERT INTO task_checklist_items (id, task_id, title, completed, position)"
                + " VALUES (?1, ?2, ?3, ?4, ?5)")
        .setParameter(1, UUID.randomUUID())
        .setParameter(2, taskId)
        .setParameter(3, title)
        .setParameter(4, completed)
        .setParameter(5, position)
        .executeUpdate();
    entityManager.clear();
  }

  private void insertOpenQuestion(UUID taskId, UUID id, String body, int sortOrder) {
    ProjectSeedSql.insertOpenQuestion(entityManager, id, taskId, body, sortOrder);
  }

  private void setNextAction(UUID taskId, String nextAction) {
    ProjectSeedSql.setNextAction(entityManager, taskId, nextAction);
  }

  private void softDelete(UUID taskId) {
    entityManager
        .getEntityManager()
        .createNativeQuery("UPDATE tasks SET deleted_at = NOW() WHERE id = ?1")
        .setParameter(1, taskId)
        .executeUpdate();
    entityManager.clear();
  }

  private void setCreatedAt(UUID taskId, String isoInstant) {
    entityManager
        .getEntityManager()
        .createNativeQuery("UPDATE tasks SET created_at = CAST(?1 AS timestamptz) WHERE id = ?2")
        .setParameter(1, isoInstant)
        .setParameter(2, taskId)
        .executeUpdate();
    entityManager.clear();
  }
}
