package works.momens.server.project.task.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import works.momens.server.common.api.FieldValidationDetails;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.outbox.OutboxAppender;
import works.momens.server.project.ProjectSeedSql;
import works.momens.server.project.blocker.BlockerWriter;
import works.momens.server.project.mention.MentionedMemberValidator;
import works.momens.server.project.milestone.MilestoneDirectory;
import works.momens.server.project.task.CreateTaskCommand;
import works.momens.server.project.task.PatchTaskCommand;
import works.momens.server.project.task.TaskOrigin;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.TaskWriter;
import works.momens.server.project.task.UpdateTaskCommand;
import works.momens.server.workspace.label.LabelAllocator;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

/**
 * task 본문 멘션 관계의 저장·갱신·역방향 조회 검증(MOM-0952).
 *
 * <p>쓰기 경로가 본문에서 추출한 멘션을 {@code task_mentions}에 차이만 반영하는지, 멤버십·형식 실패가 쓰기 전체를 거부하는지, 역방향 조회 SQL이
 * {@code (mentioned_user_id, created_at)} 인덱스를 사용할 수 있는지를 실제 PostgreSQL에서 확인합니다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, TaskWriterImpl.class, MentionedMemberValidator.class})
class TaskMentionIntegrationTest extends AbstractPostgresIntegrationTest {

  @MockitoBean private MilestoneDirectory milestoneDirectory;
  @MockitoBean private WorkspaceMembershipReader workspaceMembershipReader;
  @MockitoBean private LabelAllocator labelAllocator;
  @MockitoBean private OutboxAppender outboxAppender;
  @MockitoBean private BlockerWriter blockerWriter;

  @Autowired private TaskWriter taskWriter;
  @Autowired private TaskRepository taskRepository;
  @Autowired private TestEntityManager entityManager;

  private UUID workspaceId;
  private UUID projectId;
  private UUID creatorId;
  private UUID alice;
  private UUID bob;

  @BeforeEach
  void setUp() {
    creatorId = ProjectSeedSql.insertUser(entityManager, "creator@momens.works");
    alice = ProjectSeedSql.insertUser(entityManager, "alice@momens.works");
    bob = ProjectSeedSql.insertUser(entityManager, "bob@momens.works");
    workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "mention");
    projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, creatorId);
    when(workspaceMembershipReader.roleOf(any(), any()))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
  }

  @Test
  @DisplayName("생성하면 본문의 멘션을 사용자당 한 건씩 저장한다")
  void createStoresDistinctMentions() {
    UUID taskId = create(mention(alice) + " " + mention(bob) + " " + mention(alice));

    assertThat(mentionedUsers(taskId)).containsOnlyKeys(alice, bob);
  }

  @Test
  @DisplayName("본문을 수정하면 차이만 반영하고 유지된 멘션의 생성 시각은 보존한다")
  void patchAppliesOnlyDifference() {
    UUID taskId = create(mention(alice) + " " + mention(bob));
    Instant keptAt = Instant.parse("2026-11-10T00:00:00Z");
    setMentionedAt(taskId, keptAt);
    entityManager.clear();
    UUID carol = ProjectSeedSql.insertUser(entityManager, "carol@momens.works");

    taskWriter.patch(patchDescription(taskId, mention(alice) + " " + mention(carol)));
    entityManager.flush();

    Map<UUID, Instant> mentions = mentionedUsers(taskId);
    assertThat(mentions).containsOnlyKeys(alice, carol);
    assertThat(mentions.get(alice)).isEqualTo(keptAt);
    assertThat(mentions.get(carol)).isAfter(keptAt);
  }

  @Test
  @DisplayName("본문을 보내지 않은 수정은 멘션을 바꾸지 않는다")
  void patchWithoutDescriptionKeepsMentions() {
    UUID taskId = create(mention(alice));

    taskWriter.patch(
        new PatchTaskCommand(
            taskId, "제목만 수정", true, null, false, null, false, null, false, null, false, null, false,
            null, false, null, false, null, false, null));
    entityManager.flush();

    assertThat(mentionedUsers(taskId)).containsOnlyKeys(alice);
  }

  @Test
  @DisplayName("새로 멘션한 사용자가 멤버가 아니면 본문과 멘션을 바꾸지 않고 거부한다")
  void rejectsNewNonMemberMention() {
    UUID taskId = create(mention(alice));
    UUID outsider = ProjectSeedSql.insertUser(entityManager, "outsider@momens.works");
    when(workspaceMembershipReader.roleOf(workspaceId, outsider)).thenReturn(Optional.empty());

    assertRejectedField(() -> taskWriter.update(update(taskId, mention(outsider))), "purpose");
    entityManager.clear();
    assertThat(taskRepository.findById(taskId).orElseThrow().getDescription())
        .isEqualTo(mention(alice));
    assertThat(mentionedUsers(taskId)).containsOnlyKeys(alice);
  }

  @Test
  @DisplayName("이미 저장된 멘션의 사용자가 멤버가 아니게 되어도 본문 수정을 막지 않는다")
  void keepsMentionOfFormerMember() {
    UUID taskId = create(mention(alice));
    when(workspaceMembershipReader.roleOf(eq(workspaceId), eq(alice))).thenReturn(Optional.empty());

    taskWriter.update(update(taskId, mention(alice) + " 내용 추가"));
    entityManager.flush();

    assertThat(mentionedUsers(taskId)).containsOnlyKeys(alice);
  }

  @Test
  @DisplayName("생성 본문에 멤버가 아닌 사용자를 멘션하면 태스크를 저장하지 않고 거부한다")
  void createRejectsNonMemberMention() {
    UUID outsider = ProjectSeedSql.insertUser(entityManager, "outsider@momens.works");
    when(workspaceMembershipReader.roleOf(workspaceId, outsider)).thenReturn(Optional.empty());

    assertRejectedField(() -> create(mention(outsider)), "description");
    assertThat(taskRepository.count()).isZero();
  }

  @Test
  @DisplayName("본문 수정에서 멤버가 아닌 사용자를 새로 멘션하면 본문과 멘션을 바꾸지 않고 거부한다")
  void patchRejectsNewNonMemberMention() {
    UUID taskId = create(mention(alice));
    UUID outsider = ProjectSeedSql.insertUser(entityManager, "outsider@momens.works");
    when(workspaceMembershipReader.roleOf(workspaceId, outsider)).thenReturn(Optional.empty());

    assertRejectedField(
        () -> taskWriter.patch(patchDescription(taskId, mention(outsider))), "description");
    entityManager.clear();
    assertThat(taskRepository.findById(taskId).orElseThrow().getDescription())
        .isEqualTo(mention(alice));
    assertThat(mentionedUsers(taskId)).containsOnlyKeys(alice);
  }

  @Test
  @DisplayName("멘션을 지웠다가 다시 넣으면 새 관계로 저장해 생성 시각이 바뀐다")
  void readdedMentionGetsNewCreatedAt() {
    UUID taskId = create(mention(alice));
    Instant firstAt = Instant.parse("2026-11-10T00:00:00Z");
    setMentionedAt(taskId, firstAt);
    entityManager.clear();

    taskWriter.patch(patchDescription(taskId, "멘션 없음"));
    entityManager.flush();
    entityManager.clear();
    taskWriter.patch(patchDescription(taskId, mention(alice)));
    entityManager.flush();

    assertThat(mentionedUsers(taskId).get(alice)).isAfter(firstAt);
  }

  @Test
  @DisplayName("멤버가 아니게 된 사용자의 멘션을 지웠다가 다시 넣으면 새 멘션으로 보고 거부한다")
  void readdingFormerMemberMentionIsRejected() {
    UUID taskId = create(mention(alice));
    taskWriter.patch(patchDescription(taskId, "멘션 없음"));
    entityManager.flush();
    entityManager.clear();
    when(workspaceMembershipReader.roleOf(workspaceId, alice)).thenReturn(Optional.empty());

    assertRejectedField(
        () -> taskWriter.patch(patchDescription(taskId, mention(alice))), "description");
  }

  @Test
  @DisplayName("UUID 형식이 잘못된 멘션은 경로마다 본문을 보낸 요청 필드의 검증 오류로 거부한다")
  void rejectsInvalidUuidWithRequestField() {
    String invalid = "[@홍길동](momens://user/abc)";
    UUID taskId = create(null);

    assertRejectedField(() -> create(invalid), "description");
    assertRejectedField(() -> taskWriter.patch(patchDescription(taskId, invalid)), "description");
    assertRejectedField(() -> taskWriter.update(update(taskId, invalid)), "purpose");
  }

  @Test
  @DisplayName("본문이 그대로인 모바일 수정은 멘션을 다시 판정하지 않는다")
  void updateWithSamePurposeSkipsMentionJudgement() {
    String invalid = "[@홍길동](momens://user/abc)";
    UUID taskId = create(null);
    entityManager
        .getEntityManager()
        .createNativeQuery("UPDATE tasks SET description = ?1 WHERE id = ?2")
        .setParameter(1, invalid)
        .setParameter(2, taskId)
        .executeUpdate();
    entityManager.clear();

    taskWriter.update(update(taskId, invalid));
    entityManager.flush();

    assertThat(mentionedUsers(taskId)).isEmpty();
  }

  @Test
  @DisplayName("역방향 조회는 삭제된 태스크를 제외하고 최근 멘션 순으로 반환한다")
  void findsActiveTasksByMentionedUser() {
    UUID older = create(mention(alice));
    UUID newer = create(mention(alice));
    UUID deleted = create(mention(alice));
    setMentionedAt(older, Instant.parse("2026-11-01T00:00:00Z"));
    setMentionedAt(newer, Instant.parse("2026-11-02T00:00:00Z"));
    taskWriter.delete(deleted, null);
    entityManager.flush();

    assertThat(taskRepository.findActiveTaskIdsByMentionedUser(alice, 10))
        .containsExactly(newer, older);
  }

  @Test
  @DisplayName("역방향 조회 SQL은 멘션 사용자와 생성 시각 인덱스를 사용할 수 있다")
  void reverseLookupCanUseIndex() {
    create(mention(alice));
    // 데이터가 적으면 정렬 비용이 작아 정렬 노드를 쓰는 계획이 선택됩니다. 인덱스가 최근 순 정렬까지 처리할 수 있는지 확인하려고
    // 정렬을 끕니다.
    entityManager
        .getEntityManager()
        .createNativeQuery("SET LOCAL enable_sort = off")
        .executeUpdate();

    @SuppressWarnings("unchecked")
    List<String> plan =
        entityManager
            .getEntityManager()
            .createNativeQuery("EXPLAIN " + TaskRepository.ACTIVE_BY_MENTIONED_USER_SQL)
            .setParameter("userId", alice)
            .setParameter("limit", 10)
            .getResultList();

    // 정렬까지 인덱스가 처리하면 계획에 Sort 노드가 남지 않습니다.
    assertThat(String.join("\n", plan))
        .contains("idx_task_mentions_mentioned_user_created_at")
        .doesNotContain("Sort");
  }

  private UUID create(String description) {
    UUID taskId =
        taskWriter
            .create(
                new CreateTaskCommand(
                    projectId,
                    workspaceId,
                    "제목",
                    description,
                    TaskStatus.TODO,
                    Set.of(TaskRole.PM),
                    TaskPriority.MEDIUM,
                    null,
                    null,
                    null,
                    TaskOrigin.MANUAL,
                    null,
                    creatorId))
            .id();
    entityManager.clear();
    return taskId;
  }

  private static PatchTaskCommand patchDescription(UUID taskId, String description) {
    return new PatchTaskCommand(
        taskId,
        null,
        false,
        description,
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
        null);
  }

  private static UpdateTaskCommand update(UUID taskId, String purpose) {
    return new UpdateTaskCommand(
        taskId,
        "제목",
        Set.of(TaskRole.PM),
        null,
        TaskPriority.MEDIUM,
        null,
        TaskStatus.TODO,
        purpose,
        List.of(),
        null);
  }

  private static void assertRejectedField(ThrowingCallable call, String field) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            FieldValidationException.class,
            exception ->
                assertThat(((FieldValidationDetails) exception.getDetails()).fields())
                    .extracting(FieldValidationDetails.FieldViolation::field)
                    .containsExactly(field));
  }

  private void setMentionedAt(UUID taskId, Instant createdAt) {
    entityManager
        .getEntityManager()
        .createNativeQuery("UPDATE task_mentions SET created_at = ?1 WHERE task_id = ?2")
        .setParameter(1, createdAt)
        .setParameter(2, taskId)
        .executeUpdate();
  }

  private Map<UUID, Instant> mentionedUsers(UUID taskId) {
    @SuppressWarnings("unchecked")
    List<Object[]> rows =
        entityManager
            .getEntityManager()
            .createNativeQuery(
                "SELECT mentioned_user_id, created_at FROM task_mentions WHERE task_id = ?1")
            .setParameter(1, taskId)
            .getResultList();
    return rows.stream().collect(Collectors.toMap(row -> (UUID) row[0], row -> (Instant) row[1]));
  }

  private static String mention(UUID userId) {
    return "[@이름](momens://user/" + userId + ")";
  }
}
