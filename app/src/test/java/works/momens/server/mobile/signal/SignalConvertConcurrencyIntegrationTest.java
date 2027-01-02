package works.momens.server.mobile.signal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.minsu.PreparedTaskDraft;
import works.momens.server.minsu.SignalTaskDraftGenerator;
import works.momens.server.minsu.TaskDraft;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskRole;
import works.momens.server.signal.SignalActionResult;
import works.momens.server.signal.SignalActionService;
import works.momens.server.signal.SignalErrorCode;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

/**
 * 같은 Signal에 대한 동시 convert-to-task가 실제 PostgreSQL에서도 task 한 건만 남기는지 검증한다(MOM-0804 완료 조건).
 *
 * <p>{@code SignalActionServiceImpl} 단위 테스트는 mock executor가 던지는 {@code
 * DataIntegrityViolationException}으로 복구 분기만 확인한다. 이 테스트는 {@code signal_actions}의 {@code
 * UNIQUE(signal_id)}가 실제로 위반되는 상황에서 패배한 요청의 task·outbox insert가 함께 rollback되고 승리한 요청의 결과로
 * replay되는지를 본다. HTTP status 매핑({@code created} → 201/200)은 {@link MobileSignalsIntegrationTest}가
 * 담당하므로 여기서는 스레드 안전성이 보장되는 서비스 public API를 직접 호출한다.
 *
 * <p>서비스 호출 앞에서만 스레드를 맞추면 한쪽이 커밋까지 끝낸 뒤 다른 쪽이 기존 ledger를 보고 정상 replay할 수 있어 경합이 재현되지 않는다. 그래서
 * rendezvous를 draft generator 경계에 둔다. generator 호출은 ledger 부재 확인 뒤·쓰기 트랜잭션 앞이라, 두 스레드가 여기서 만나면 양쪽
 * 모두 "처리 이력 없음"을 확인한 상태로 insert에 진입하는 것이 보장된다. generator 호출이 2회라는 사실은 두 요청이 모두 쓰기 경로까지 들어갔다는 뜻이므로,
 * {@code created=false}가 조기 ledger 조회가 아니라 unique 위반 복구에서 나왔음을 함께 고정한다.
 */
@SpringBootTest
class SignalConvertConcurrencyIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final int CONCURRENT_REQUESTS = 2;

  @Autowired private SignalActionService signalActionService;
  @Autowired private UserService userService;
  @Autowired private JdbcTemplate jdbcTemplate;

  @MockitoBean private SignalTaskDraftGenerator taskDraftGenerator;

  @Test
  @DisplayName("동시 convert 요청은 task·ledger·outbox를 한 벌만 남기고 패배 요청은 replay로 되돌린다")
  void concurrentConvertsCreateExactlyOneTask() throws Exception {
    UserProfile cheolsu = userService.findOrCreate("signals-it-race@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("signals-race");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "signals-race-project");
    UUID signal = insertSignal(workspace, project, "risk", "이탈 가능성 발견");

    CyclicBarrier barrier = new CyclicBarrier(CONCURRENT_REQUESTS);
    when(taskDraftGenerator.prepare(any()))
        .thenAnswer(invocation -> {
          barrier.await(10, TimeUnit.SECONDS);
          TaskDraft draft = new TaskDraft("이탈 가능성 점검", TaskRole.PM, TaskPriority.MEDIUM);
          return (PreparedTaskDraft) () -> draft;
        });
    Callable<SignalActionResult> convert =
        () -> signalActionService.convertToTask(signal, cheolsu.id());
    List<SignalActionResult> results = runConcurrently(convert, convert);

    // 두 요청 모두 ledger 부재를 확인하고 쓰기 경로까지 들어갔다(= 실제 unique 경합이 일어났다).
    verify(taskDraftGenerator, times(CONCURRENT_REQUESTS)).prepare(any());
    assertThat(results).filteredOn(SignalActionResult::created).hasSize(1);
    assertThat(results).filteredOn(result -> !result.created()).hasSize(1);
    assertThat(results).extracting(result -> result.task().id()).containsOnly(taskId(project));

    assertThat(countTasks(project)).isEqualTo(1);
    assertThat(countActions(signal)).isEqualTo(1);
    assertThat(countEvents(workspace, "signal.converted_to_task")).isEqualTo(1);
    assertThat(countEvents(workspace, "task.created")).isEqualTo(1);
  }

  @Test
  @DisplayName("검토 완료한 Signal을 동시에 convert해도 task는 하나만 생기고 패배 요청은 replay로 되돌린다")
  void concurrentConvertsOfReviewedSignalCreateExactlyOneTask() throws Exception {
    UserProfile cheolsu =
        userService.findOrCreate("signals-it-race-reviewed@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("signals-race-reviewed");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "signals-race-reviewed-project");
    UUID signal = insertSignal(workspace, project, "risk", "이탈 가능성 발견");
    signalActionService.review(signal, cheolsu.id());

    CyclicBarrier barrier = new CyclicBarrier(CONCURRENT_REQUESTS);
    when(taskDraftGenerator.prepare(any()))
        .thenAnswer(invocation -> {
          barrier.await(10, TimeUnit.SECONDS);
          TaskDraft draft = new TaskDraft("이탈 가능성 점검", TaskRole.PM, TaskPriority.MEDIUM);
          return (PreparedTaskDraft) () -> draft;
        });
    Callable<SignalActionResult> convert =
        () -> signalActionService.convertToTask(signal, cheolsu.id());
    List<SignalActionResult> results = runConcurrently(convert, convert);

    assertThat(results)
        .extracting(SignalActionResult::created)
        .containsExactlyInAnyOrder(true, false);
    assertThat(results).extracting(result -> result.task().id()).containsOnly(taskId(project));
    assertThat(countTasks(project)).isEqualTo(1);
    assertThat(countActions(signal)).isEqualTo(1);
    assertThat(countEvents(workspace, "signal.converted_to_task")).isEqualTo(1);
  }

  @Test
  @DisplayName("convert가 처리 이력이 없음을 확인한 뒤 review가 먼저 저장돼도 태스크로 전환한다")
  void convertsWhenReviewIsSavedFirst() throws Exception {
    UserProfile cheolsu =
        userService.findOrCreate("signals-it-race-review-first@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("signals-race-review-first");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "signals-race-review-first-project");
    UUID signal = insertSignal(workspace, project, "risk", "이탈 가능성 발견");
    when(taskDraftGenerator.prepare(any()))
        .thenAnswer(invocation -> {
          signalActionService.review(signal, cheolsu.id());
          TaskDraft draft = new TaskDraft("이탈 가능성 점검", TaskRole.PM, TaskPriority.MEDIUM);
          return (PreparedTaskDraft) () -> draft;
        });

    SignalActionResult result = signalActionService.convertToTask(signal, cheolsu.id());

    assertThat(result.created()).isTrue();
    assertThat(countTasks(project)).isEqualTo(1);
    assertThat(countActions(signal)).isEqualTo(1);
  }

  @Test
  @DisplayName("dismiss 두 건과 review 한 건이 동시에 들어와도 dismiss는 한 번만 처리되고 모두 정의된 결과로 응답한다")
  void concurrentDismissesAndReviewLeaveOneDismiss() throws Exception {
    UserProfile cheolsu =
        userService.findOrCreate("signals-it-race-dismiss@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("signals-race-dismiss");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "signals-race-dismiss-project");
    ExecutorService pool = Executors.newFixedThreadPool(3);
    try {
      // 세 요청이 겹치는 순서는 정할 수 없으므로 여러 번 반복합니다.
      for (int i = 0; i < 20; i++) {
        UUID signal = insertSignal(workspace, project, "risk", "이탈 가능성 발견");
        CyclicBarrier start = new CyclicBarrier(3);
        Callable<Boolean> dismiss =
            () -> {
              start.await(10, TimeUnit.SECONDS);
              return signalActionService.dismiss(signal, cheolsu.id()).created();
            };
        Callable<Boolean> review =
            () -> {
              start.await(10, TimeUnit.SECONDS);
              try {
                return signalActionService.review(signal, cheolsu.id()).created();
              } catch (BusinessException dismissedFirst) {
                assertThat(dismissedFirst.getErrorCode())
                    .isEqualTo(SignalErrorCode.SIGNAL_INVALID_STATE);
                return false;
              }
            };
        Future<Boolean> first = pool.submit(dismiss);
        Future<Boolean> second = pool.submit(dismiss);
        Future<Boolean> reviewed = pool.submit(review);

        assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(true, false);
        reviewed.get();
        assertThat(countActions(signal)).isEqualTo(1);
      }
    } finally {
      pool.shutdownNow();
    }
    assertThat(countEvents(workspace, "signal.dismissed")).isEqualTo(20);
  }

  private static List<SignalActionResult> runConcurrently(
      Callable<SignalActionResult> first, Callable<SignalActionResult> second) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_REQUESTS);
    try {
      List<Future<SignalActionResult>> futures =
          pool.invokeAll(List.of(first, second), 20, TimeUnit.SECONDS);
      return List.of(futures.get(0).get(), futures.get(1).get());
    } finally {
      pool.shutdownNow();
    }
  }

  private UUID taskId(UUID projectId) {
    return jdbcTemplate.queryForObject(
        "SELECT id FROM tasks WHERE project_id = ?", UUID.class, projectId);
  }

  private Integer countTasks(UUID projectId) {
    return jdbcTemplate.queryForObject(
        "SELECT COUNT(*) FROM tasks WHERE project_id = ?", Integer.class, projectId);
  }

  private Integer countActions(UUID signalId) {
    return jdbcTemplate.queryForObject(
        "SELECT COUNT(*) FROM signal_actions WHERE signal_id = ?", Integer.class, signalId);
  }

  private Integer countEvents(UUID workspaceId, String eventType) {
    return jdbcTemplate.queryForObject(
        "SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ? AND event_type = ?",
        Integer.class,
        workspaceId,
        eventType);
  }

  private UUID insertWorkspace(String slug) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, ?, ?)", id, "모멘스", slug);
    return id;
  }

  private void addMember(UUID workspaceId, UUID userId, String role) {
    jdbcTemplate.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, ?)",
        workspaceId,
        userId,
        role);
  }

  private UUID insertProject(UUID workspaceId, UUID ownerId, String name) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO projects (id, workspace_id, name, owner_id) VALUES (?, ?, ?, ?)",
        id,
        workspaceId,
        name,
        ownerId);
    return id;
  }

  private UUID insertSignal(UUID workspaceId, UUID projectId, String type, String title) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO signals (id, workspace_id, project_id, type, title, description, occurred_at)"
            + " VALUES (?, ?, ?, ?, ?, ?, now())",
        id,
        workspaceId,
        projectId,
        type,
        title,
        "권한 요청 타이밍이 늦어 이탈 가능성이 있습니다.");
    return id;
  }
}
