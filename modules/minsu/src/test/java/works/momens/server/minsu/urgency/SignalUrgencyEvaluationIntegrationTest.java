package works.momens.server.minsu.urgency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.minsu.SignalUrgency;
import works.momens.server.minsu.SignalUrgencyInput;
import works.momens.server.minsu.llm.LlmClient;
import works.momens.server.minsu.llm.LlmConfigStatus;
import works.momens.server.minsu.llm.LlmExecutionProperties;
import works.momens.server.minsu.llm.LlmResponse;
import works.momens.server.minsu.llm.MinsuJson;
import works.momens.server.minsu.llm.ModelSelection;
import works.momens.server.workspace.WorkspaceSeedSql;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
class SignalUrgencyEvaluationIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final LlmExecutionProperties EXECUTION =
      new LlmExecutionProperties(
          Duration.ofSeconds(2),
          Duration.ofSeconds(3),
          Duration.ofSeconds(4),
          2,
          List.of(Duration.ofSeconds(1)),
          2);
  private static final MinsuSignalUrgencyProperties ENABLED =
      new MinsuSignalUrgencyProperties(true, EXECUTION);

  @Autowired private SignalUrgencyEvaluationRepository repository;
  @Autowired private TestEntityManager entityManager;

  private final LlmClient llmClient = mock(LlmClient.class);
  private final LlmConfigStatus llmStatus = mock(LlmConfigStatus.class);
  private final MinsuJson json = new MinsuJson();

  private SignalUrgencyEvaluationLedger ledger;
  private SignalUrgencyExecutor executor;
  private SignalUrgencyScheduler scheduler;
  private UUID workspaceId;

  @BeforeEach
  void setUp() {
    when(llmStatus.valid()).thenReturn(true);
    when(llmStatus.providerTag()).thenReturn("google");
    when(llmStatus.modelTag()).thenReturn("model");
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    ledger = new SignalUrgencyEvaluationLedger(repository, ENABLED);
    executor =
        new SignalUrgencyExecutor(
            new SignalUrgencyAttempt(
                ENABLED,
                useCase -> new ModelSelection(useCase, "google", "model", "project", "global"),
                llmClient,
                new SignalUrgencyPrompt(),
                json,
                new SignalUrgencyObservability(
                    meterRegistry, ObservationRegistry.NOOP, ENABLED, llmStatus)),
            ENABLED,
            meterRegistry);
    scheduler = new SignalUrgencyScheduler(ledger, executor, llmStatus, meterRegistry);
    workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "ws-" + UUID.randomUUID());
  }

  @AfterEach
  void shutdown() {
    executor.destroy();
  }

  @ParameterizedTest
  @EnumSource(SignalUrgency.class)
  @DisplayName("LLM이 반환한 시급도를 저장하고, 워크스페이스가 일치하는 경우에만 조회할 수 있다")
  void storesEvaluatedUrgency(SignalUrgency urgency) {
    UUID signalId = enroll(true);
    respond("{\"urgency\":\"" + urgency.value() + "\"}", "STOP");

    scheduler.runPass();

    assertThat(urgencyOf(workspaceId, signalId)).containsExactly(Map.entry(signalId, urgency));
    assertThat(urgencyOf(UUID.randomUUID(), signalId)).isEmpty();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      quoteCharacter = '`',
      value = {
        "{\"urgency\":\"urgent\"};STOP",
        "{};STOP",
        "high;STOP",
        "{\"urgency\":\"high\"};SAFETY"
      })
  @DisplayName("정해진 값이 아니거나 정상적으로 끝나지 않은 응답은 저장하지 않고 재시도를 예약한다")
  void retriesInvalidOutput(String body, String finishReason) {
    UUID signalId = enroll(true);
    respond(body, finishReason);

    scheduler.runPass();

    assertThat(urgencyOf(workspaceId, signalId)).isEmpty();
    assertThat(evaluationOf(signalId).getStatus()).isEqualTo("pending");
  }

  @Test
  @DisplayName("재시도를 모두 소진하면 failed로 종료하고 다시 claim하지 않는다")
  void failsAfterRetriesExhausted() {
    UUID signalId = enroll(true);

    for (int attempt = 0; attempt < EXECUTION.maxAttempts(); attempt++) {
      ledger.record(
          ledger.claimDue(1).getFirst(),
          SignalUrgencyAttempt.Result.failed(EvaluationOutcome.PROVIDER_ERROR));
      update("next_attempt_at", signalId);
    }

    assertThat(evaluationOf(signalId).getStatus()).isEqualTo("failed");
    assertThat(ledger.claimDue(1)).isEmpty();
  }

  @Test
  @DisplayName("lease 만료 후 다시 claim된 경우 이전 claim의 결과를 무시한다")
  void discardsResultOfReclaimedAttempt() {
    UUID signalId = enroll(true);
    SignalUrgencyEvaluationLedger.Claim expired = ledger.claimDue(1).getFirst();
    update("lease_expires_at", signalId);
    SignalUrgencyEvaluationLedger.Claim current = ledger.claimDue(1).getFirst();

    ledger.record(expired, evaluated(SignalUrgency.LOW));
    assertThat(urgencyOf(workspaceId, signalId)).isEmpty();
    ledger.record(current, evaluated(SignalUrgency.HIGH));

    assertThat(urgencyOf(workspaceId, signalId)).containsEntry(signalId, SignalUrgency.HIGH);
  }

  @Test
  @DisplayName("같은 Signal을 다시 접수해도 이미 끝난 평가를 유지한다")
  void keepsEvaluationOnReEnrollment() {
    UUID signalId = enroll(true);
    ledger.record(ledger.claimDue(1).getFirst(), evaluated(SignalUrgency.HIGH));

    evaluator(true).enroll(input(signalId));

    assertThat(ledger.claimDue(1)).isEmpty();
    assertThat(urgencyOf(workspaceId, signalId)).containsEntry(signalId, SignalUrgency.HIGH);
  }

  @Test
  @DisplayName("평가 중에 워크스페이스가 삭제되면 결과를 무시한다")
  void ignoresResultOfDeletedWorkspace() {
    UUID signalId = enroll(true);
    SignalUrgencyEvaluationLedger.Claim claim = ledger.claimDue(1).getFirst();
    entityManager.flush();
    entityManager
        .getEntityManager()
        .createNativeQuery("DELETE FROM workspaces WHERE id = ?1")
        .setParameter(1, workspaceId)
        .executeUpdate();
    entityManager.clear();

    ledger.record(claim, evaluated(SignalUrgency.HIGH));

    assertThat(urgencyOf(workspaceId, signalId)).isEmpty();
  }

  @Test
  @DisplayName("기능이 비활성화된 경우 평가를 접수하지 않는다")
  void doesNotEnrollWhenDisabled() {
    enroll(false);

    assertThat(ledger.claimDue(1)).isEmpty();
  }

  @Test
  @DisplayName("LLM 설정이 유효하지 않으면 시도 횟수를 쓰지 않고 접수된 평가를 유지한다")
  void keepsPendingWhenLlmConfigIsInvalid() {
    UUID signalId = enroll(true);
    when(llmStatus.valid()).thenReturn(false);

    scheduler.runPass();

    verifyNoInteractions(llmClient);
    assertThat(evaluationOf(signalId).getStatus()).isEqualTo("pending");
    assertThat(evaluationOf(signalId).getAttemptCount()).isZero();
  }

  @Test
  @DisplayName("마감까지 남은 기간을 판단하도록 생성 시각을 입력 데이터에 담는다")
  void passesCreatedAt() {
    enroll(true);

    assertThat(ledger.claimDue(1).getFirst().signalJson()).contains("2027-01-02T09:00+09:00");
  }

  @ParameterizedTest
  @MethodSource("claimQueries")
  @DisplayName("평가 대상 조회 시 부분 인덱스를 사용할 수 있다")
  void claimIndexIsUsableForClaimPredicate(String sql, String index) {
    entityManager
        .getEntityManager()
        .createNativeQuery("SET LOCAL enable_seqscan = off")
        .executeUpdate();

    @SuppressWarnings("unchecked")
    List<String> plan =
        entityManager
            .getEntityManager()
            .createNativeQuery("EXPLAIN " + sql)
            .setParameter("limit", 10)
            .getResultList();

    assertThat(String.join("\n", plan)).contains(index);
  }

  private static Stream<Arguments> claimQueries() {
    return Stream.of(
        Arguments.of(
            SignalUrgencyEvaluationRepository.LOCK_DUE_PENDING_SQL,
            "idx_minsu_signal_urgency_evaluations_pending_next_attempt"),
        Arguments.of(
            SignalUrgencyEvaluationRepository.LOCK_EXPIRED_PROCESSING_SQL,
            "idx_minsu_signal_urgency_evaluations_expired_lease"));
  }

  private UUID enroll(boolean enabled) {
    UUID signalId = UUID.randomUUID();
    evaluator(enabled).enroll(input(signalId));
    return signalId;
  }

  private DefaultSignalUrgencyEvaluator evaluator(boolean enabled) {
    return new DefaultSignalUrgencyEvaluator(
        repository, new MinsuSignalUrgencyProperties(enabled, EXECUTION), json);
  }

  private SignalUrgencyInput input(UUID signalId) {
    return new SignalUrgencyInput(
        workspaceId,
        signalId,
        new SignalUrgencyInput.Signal(
            OffsetDateTime.parse("2027-01-02T09:00:00+09:00"),
            "risk",
            "결제 실패 증가",
            "카드 결제 실패가 늘었다",
            null,
            List.of(new SignalUrgencyInput.Evidence("결제", "실패 증가", "매출 감소"))));
  }

  private void respond(String body, String finishReason) {
    when(llmClient.generate(any(), any(), any()))
        .thenReturn(new LlmResponse(true, finishReason, body, "id", LlmResponse.TokenUsage.EMPTY));
  }

  private static SignalUrgencyAttempt.Result evaluated(SignalUrgency urgency) {
    return new SignalUrgencyAttempt.Result(urgency, EvaluationOutcome.EVALUATED);
  }

  private Map<UUID, SignalUrgency> urgencyOf(UUID workspaceId, UUID signalId) {
    return new DefaultSignalUrgencyReader(repository)
        .findBySignalIds(workspaceId, List.of(signalId));
  }

  private SignalUrgencyEvaluation evaluationOf(UUID signalId) {
    return repository.findAll().stream()
        .filter(evaluation -> evaluation.getSignalId().equals(signalId))
        .findFirst()
        .orElseThrow();
  }

  /** 대기 시각이나 lease를 지난 시각으로 바꿉니다. 값이 없는 행은 그대로 둡니다. */
  private void update(String column, UUID signalId) {
    entityManager.flush();
    entityManager
        .getEntityManager()
        .createNativeQuery(
            "UPDATE minsu_signal_urgency_evaluations SET "
                + column
                + " = NOW() - INTERVAL '1 minute' WHERE signal_id = ?1 AND "
                + column
                + " IS NOT NULL")
        .setParameter(1, signalId)
        .executeUpdate();
    entityManager.clear();
  }
}
