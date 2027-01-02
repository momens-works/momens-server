package works.momens.server.signal.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
  @DisplayName("replaceReview는 review 기록의 action, task, 처리자, 시각을 바꾼다")
  void replacesReview() {
    saveAction("review");
    UUID taskId = UUID.randomUUID();
    UUID otherUserId = UUID.randomUUID();
    Instant processedAt = Instant.parse("2027-01-02T00:00:00Z");

    int replaced =
        signalActionRepository.replaceReview(
            SIGNAL_ID, "convert_to_task", taskId, otherUserId, processedAt);
    entityManager.clear();

    SignalAction action = signalActionRepository.findBySignalId(SIGNAL_ID).orElseThrow();
    assertThat(replaced).isEqualTo(1);
    assertThat(action.getActionType()).isEqualTo("convert_to_task");
    assertThat(action.getResultTaskId()).isEqualTo(taskId);
    assertThat(action.getProcessedByUserId()).isEqualTo(otherUserId);
    assertThat(action.getProcessedAt()).isEqualTo(processedAt);
  }

  @Test
  @DisplayName("replaceReview는 review가 아닌 기록을 바꾸지 않는다")
  void doesNotReplaceFinalAction() {
    saveAction("dismiss");

    int replaced =
        signalActionRepository.replaceReview(
            SIGNAL_ID, "convert_to_task", UUID.randomUUID(), USER_ID, Instant.now());
    entityManager.clear();

    assertThat(replaced).isZero();
    assertThat(signalActionRepository.findBySignalId(SIGNAL_ID).orElseThrow().getActionType())
        .isEqualTo("dismiss");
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
