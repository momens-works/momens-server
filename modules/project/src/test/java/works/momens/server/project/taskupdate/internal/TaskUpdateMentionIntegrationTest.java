package works.momens.server.project.taskupdate.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import works.momens.server.project.ProjectSeedSql;
import works.momens.server.project.mention.MentionedMemberValidator;
import works.momens.server.project.taskupdate.CreateTaskUpdateCommand;
import works.momens.server.project.taskupdate.TaskUpdateDetail;
import works.momens.server.project.taskupdate.TaskUpdateKind;
import works.momens.server.project.taskupdate.TaskUpdateWriter;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

/**
 * task 댓글 멘션 관계의 저장과 역방향 조회 검증(MOM-0952).
 *
 * <p>댓글 생성이 멘션 관계를 댓글 생성 시각으로 함께 저장하는지, 활동 기록은 멘션 원천이 아닌지, 멤버가 아닌 사용자 멘션이 댓글 저장 전체를 거부하는지, 역방향 조회가
 * 삭제된 댓글과 삭제된 태스크를 제외하고 인덱스를 사용할 수 있는지를 실제 PostgreSQL에서 확인합니다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, TaskUpdateWriterImpl.class, MentionedMemberValidator.class})
class TaskUpdateMentionIntegrationTest extends AbstractPostgresIntegrationTest {

  @MockitoBean private WorkspaceMembershipReader workspaceMembershipReader;

  @Autowired private TaskUpdateWriter taskUpdateWriter;
  @Autowired private TaskUpdateRepository taskUpdateRepository;
  @Autowired private TaskUpdateMentionRepository taskUpdateMentionRepository;
  @Autowired private TestEntityManager entityManager;

  private UUID workspaceId;
  private UUID projectId;
  private UUID taskId;
  private UUID authorId;
  private UUID alice;

  @BeforeEach
  void setUp() {
    authorId = ProjectSeedSql.insertUser(entityManager, "author@momens.works");
    alice = ProjectSeedSql.insertUser(entityManager, "alice@momens.works");
    workspaceId = ProjectSeedSql.insertWorkspace(entityManager, "comment-mention");
    projectId = ProjectSeedSql.insertProject(entityManager, workspaceId, authorId);
    taskId = ProjectSeedSql.insertTask(entityManager, workspaceId, projectId);
    when(workspaceMembershipReader.roleOf(any(), any()))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
  }

  @Test
  @DisplayName("댓글을 생성하면 멘션 관계를 댓글 생성 시각으로 함께 저장한다")
  void storesMentionsWithCommentCreatedAt() {
    TaskUpdateDetail comment =
        comment(mention(alice) + " " + mention(authorId) + " " + mention(alice));
    entityManager.flush();

    Map<UUID, Instant> mentions = mentionedUsers(comment.id());
    // 메모리의 Instant는 DB보다 정밀도가 높을 수 있으므로 저장된 댓글 시각과 비교합니다.
    Instant commentCreatedAt =
        (Instant)
            entityManager
                .getEntityManager()
                .createNativeQuery("SELECT created_at FROM task_updates WHERE id = ?1")
                .setParameter(1, comment.id())
                .getSingleResult();
    assertThat(mentions).containsOnlyKeys(alice, authorId);
    assertThat(mentions.values()).containsOnly(commentCreatedAt);
  }

  @Test
  @DisplayName("활동 기록은 멘션 원천이 아니므로 관계를 저장하지 않는다")
  void ignoresActivityUpdates() {
    TaskUpdateDetail update =
        taskUpdateWriter.create(
            new CreateTaskUpdateCommand(
                taskId,
                workspaceId,
                projectId,
                authorId,
                mention(alice) + " [@잘못된](momens://user/abc)",
                TaskUpdateKind.UPDATE,
                Map.of()));
    entityManager.flush();

    assertThat(mentionedUsers(update.id())).isEmpty();
  }

  @Test
  @DisplayName("멤버가 아닌 사용자를 멘션하면 댓글을 저장하지 않고 body 필드의 검증 오류로 거부한다")
  void rejectsNonMemberMention() {
    UUID outsider = ProjectSeedSql.insertUser(entityManager, "outsider@momens.works");
    when(workspaceMembershipReader.roleOf(workspaceId, outsider)).thenReturn(Optional.empty());

    assertRejectedBody(() -> comment(mention(outsider)));
    assertThat(taskUpdateRepository.countByTaskIdAndDeletedAtIsNull(taskId)).isZero();
  }

  @Test
  @DisplayName("UUID 형식이 잘못된 멘션은 body 필드의 검증 오류로 거부한다")
  void rejectsInvalidUuidWithBodyField() {
    assertRejectedBody(() -> comment("[@홍길동](momens://user/abc)"));
  }

  private static void assertRejectedBody(ThrowingCallable call) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            FieldValidationException.class,
            exception ->
                assertThat(((FieldValidationDetails) exception.getDetails()).fields())
                    .extracting(FieldValidationDetails.FieldViolation::field)
                    .containsExactly("body"));
  }

  @Test
  @DisplayName("역방향 조회는 삭제된 댓글만 제외하고 최근 멘션 순으로 반환하며 태스크의 삭제 여부는 거르지 않는다")
  void findsActiveCommentsByMentionedUser() {
    UUID older = comment(mention(alice)).id();
    UUID newer = comment(mention(alice)).id();
    UUID deletedComment = comment(mention(alice)).id();
    UUID deletedTask = ProjectSeedSql.insertTask(entityManager, workspaceId, projectId);
    UUID onDeletedTask =
        taskUpdateWriter
            .create(
                new CreateTaskUpdateCommand(
                    deletedTask,
                    workspaceId,
                    projectId,
                    authorId,
                    mention(alice),
                    TaskUpdateKind.COMMENT,
                    Map.of()))
            .id();
    taskUpdateWriter.delete(taskId, deletedComment, authorId);
    entityManager.flush();
    setMentionedAt(older, Instant.parse("2026-11-01T00:00:00Z"));
    setMentionedAt(newer, Instant.parse("2026-11-02T00:00:00Z"));
    setMentionedAt(onDeletedTask, Instant.parse("2026-11-03T00:00:00Z"));
    entityManager
        .getEntityManager()
        .createNativeQuery("UPDATE tasks SET deleted_at = NOW() WHERE id = ?1")
        .setParameter(1, deletedTask)
        .executeUpdate();

    assertThat(taskUpdateMentionRepository.findActiveTaskUpdateIdsByMentionedUser(alice, 10))
        .containsExactly(onDeletedTask, newer, older)
        .doesNotContain(deletedComment);
  }

  @Test
  @DisplayName("역방향 조회 SQL은 멘션 사용자와 생성 시각 인덱스를 사용할 수 있다")
  void reverseLookupCanUseIndex() {
    comment(mention(alice));
    entityManager.flush();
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
            .createNativeQuery(
                "EXPLAIN " + TaskUpdateMentionRepository.ACTIVE_BY_MENTIONED_USER_SQL)
            .setParameter("userId", alice)
            .setParameter("limit", 10)
            .getResultList();

    // 정렬까지 인덱스가 처리하면 계획에 Sort 노드가 남지 않습니다.
    assertThat(String.join("\n", plan))
        .contains("idx_task_update_mentions_mentioned_user_created_at")
        .doesNotContain("Sort");
  }

  private TaskUpdateDetail comment(String body) {
    return taskUpdateWriter.create(
        new CreateTaskUpdateCommand(
            taskId, workspaceId, projectId, authorId, body, TaskUpdateKind.COMMENT, Map.of()));
  }

  private void setMentionedAt(UUID taskUpdateId, Instant createdAt) {
    entityManager
        .getEntityManager()
        .createNativeQuery(
            "UPDATE task_update_mentions SET created_at = ?1 WHERE task_update_id = ?2")
        .setParameter(1, createdAt)
        .setParameter(2, taskUpdateId)
        .executeUpdate();
  }

  private Map<UUID, Instant> mentionedUsers(UUID taskUpdateId) {
    @SuppressWarnings("unchecked")
    List<Object[]> rows =
        entityManager
            .getEntityManager()
            .createNativeQuery(
                "SELECT mentioned_user_id, created_at FROM task_update_mentions"
                    + " WHERE task_update_id = ?1")
            .setParameter(1, taskUpdateId)
            .getResultList();
    return rows.stream().collect(Collectors.toMap(row -> (UUID) row[0], row -> (Instant) row[1]));
  }

  private static String mention(UUID userId) {
    return "[@이름](momens://user/" + userId + ")";
  }
}
