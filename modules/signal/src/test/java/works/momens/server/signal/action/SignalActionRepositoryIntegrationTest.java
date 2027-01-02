package works.momens.server.signal.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.workspace.WorkspaceSeedSql;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
class SignalActionRepositoryIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final UUID SIGNAL_ID = UUID.randomUUID();
  private static final UUID USER_ID = UUID.randomUUID();

  @Autowired private SignalActionRepository signalActionRepository;
  @Autowired private TestEntityManager entityManager;

  private UUID workspaceId;

  @BeforeEach
  void insertWorkspace() {
    workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "ws-" + UUID.randomUUID());
  }

  @Test
  @DisplayName("저장한 값을 그대로 조회한다")
  void savesAndFindsBySignalId() {
    UUID taskId = UUID.randomUUID();
    signalActionRepository.save(
        SignalAction.builder()
            .workspaceId(workspaceId)
            .signalId(SIGNAL_ID)
            .actionType("convert_to_task")
            .resultTaskId(taskId)
            .processedByUserId(USER_ID)
            .build());
    entityManager.flush();
    entityManager.clear();

    Optional<SignalAction> found = signalActionRepository.findBySignalId(SIGNAL_ID);

    assertThat(found).isPresent();
    assertThat(found.get().getActionType()).isEqualTo("convert_to_task");
    assertThat(found.get().getResultTaskId()).isEqualTo(taskId);
    assertThat(found.get().getWorkspaceId()).isEqualTo(workspaceId);
  }

  @Test
  @DisplayName("같은 signal_id 두 번째 저장은 UNIQUE 제약 위반으로 실패한다")
  void rejectsDuplicateSignalId() {
    signalActionRepository.saveAndFlush(
        SignalAction.builder()
            .workspaceId(workspaceId)
            .signalId(SIGNAL_ID)
            .actionType("dismiss")
            .processedByUserId(USER_ID)
            .build());

    assertThatThrownBy(() ->
            signalActionRepository.saveAndFlush(
                SignalAction.builder()
                    .workspaceId(workspaceId)
                    .signalId(SIGNAL_ID)
                    .actionType("convert_to_task")
                    .processedByUserId(USER_ID)
                    .build()))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("처리 기록이 없으면 새로 저장한다")
  void savesWhenNotProcessed() {
    UUID taskId = UUID.randomUUID();

    assertThat(saveOrReplaceReview("convert_to_task", taskId, USER_ID)).isEqualTo(1);

    SignalAction action = signalActionRepository.findBySignalId(SIGNAL_ID).orElseThrow();
    assertThat(action.getWorkspaceId()).isEqualTo(workspaceId);
    assertThat(action.getActionType()).isEqualTo("convert_to_task");
    assertThat(action.getResultTaskId()).isEqualTo(taskId);
    assertThat(action.getProcessedByUserId()).isEqualTo(USER_ID);
    assertThat(action.getProcessedAt()).isNotNull();
    assertThat(action.getCreatedAt()).isNotNull();
    assertThat(action.getUpdatedAt()).isNotNull();
  }

  @Test
  @DisplayName("review 기록은 다른 action으로 바꾸고 task, 처리자, 시각을 갱신한다")
  void replacesReview() {
    saveAction("review");
    Instant past = Instant.parse("2027-01-01T00:00:00Z");
    entityManager
        .getEntityManager()
        .createNativeQuery(
            "UPDATE signal_actions SET processed_at = :past, updated_at = :past WHERE signal_id = :id")
        .setParameter("past", past)
        .setParameter("id", SIGNAL_ID)
        .executeUpdate();
    UUID taskId = UUID.randomUUID();
    UUID otherUserId = UUID.randomUUID();

    assertThat(saveOrReplaceReview("convert_to_task", taskId, otherUserId)).isEqualTo(1);

    SignalAction action = signalActionRepository.findBySignalId(SIGNAL_ID).orElseThrow();
    assertThat(action.getActionType()).isEqualTo("convert_to_task");
    assertThat(action.getResultTaskId()).isEqualTo(taskId);
    assertThat(action.getProcessedByUserId()).isEqualTo(otherUserId);
    assertThat(action.getProcessedAt()).isAfter(past);
    assertThat(action.getUpdatedAt()).isAfter(past);
  }

  @ParameterizedTest
  @CsvSource({
    "review, review",
    "dismiss, review",
    "dismiss, dismiss",
    "dismiss, convert_to_task",
    "convert_to_task, review",
    "convert_to_task, dismiss",
    "convert_to_task, convert_to_task"
  })
  @DisplayName("확정된 기록이나 review를 다시 review하는 요청은 기존 기록을 바꾸지 않는다")
  void keepsExistingAction(String existing, String requested) {
    saveAction(existing);

    assertThat(saveOrReplaceReview(requested, null, UUID.randomUUID())).isZero();

    SignalAction action = signalActionRepository.findBySignalId(SIGNAL_ID).orElseThrow();
    assertThat(action.getActionType()).isEqualTo(existing);
    assertThat(action.getProcessedByUserId()).isEqualTo(USER_ID);
  }

  private int saveOrReplaceReview(String actionType, UUID resultTaskId, UUID userId) {
    int saved =
        signalActionRepository.saveOrReplaceReview(
            UUID.randomUUID(), workspaceId, SIGNAL_ID, actionType, resultTaskId, userId);
    entityManager.clear();
    return saved;
  }

  private void saveAction(String actionType) {
    signalActionRepository.saveAndFlush(
        SignalAction.builder()
            .workspaceId(workspaceId)
            .signalId(SIGNAL_ID)
            .actionType(actionType)
            .processedByUserId(USER_ID)
            .build());
  }
}
