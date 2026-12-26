package works.momens.server.minsu.digest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.minsu.MinsuLlmTestFixture;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.minsu.llm.LlmClient;
import works.momens.server.minsu.llm.LlmConfigStatus;
import works.momens.server.minsu.llm.MinsuJson;
import works.momens.server.minsu.llm.ModelSelection;
import works.momens.server.minsu.llm.ModelSelectionPolicy;
import works.momens.server.workspace.WorkspaceSeedSql;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
  JpaAuditingConfig.class,
  MinsuLlmTestFixture.Config.class,
  SignalDigestGenerationLedgerIntegrationTest.Config.class
})
class SignalDigestGenerationLedgerIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final Instant TODAY_FROM = Instant.parse("2999-11-28T21:00:00Z");
  private static final Instant TODAY_TO = Instant.parse("2999-11-29T21:00:00Z");
  private static final Instant PAST_FROM = Instant.parse("2020-11-28T21:00:00Z");
  private static final Instant PAST_TO = Instant.parse("2020-11-29T21:00:00Z");

  @Autowired private DefaultSignalDigestGenerator generator;
  @Autowired private DefaultSignalDigestReader reader;
  @Autowired private SignalDigestGenerationLedger ledger;
  @Autowired private SignalDigestScheduler scheduler;
  @Autowired private SignalDigestExecutor executor;
  @Autowired private SignalDigestGenerationRepository repository;
  @Autowired private MinsuLlmTestFixture llm;
  @Autowired private EntityManager entityManager;
  @Autowired private TestEntityManager testEntityManager;

  @Test
  @DisplayName("요약 대상 시간 범위와 워크스페이스가 모두 일치하는 경우에만 요약 문단을 조회할 수 있다")
  void storesGeneratedSummaryForTheCoveredRange() {
    SignalDigestInput input = input(TODAY_FROM, TODAY_TO, "first");
    llm.respondWithSummary("summary-1");

    generator.enroll(input);
    scheduler.runPass();

    assertThat(summaryOf(input)).contains("summary-1");
    assertThat(
            reader.findByCoveredRange(
                UUID.randomUUID(), input.projectId(), input.coveredFrom(), input.coveredTo()))
        .isEmpty();
  }

  @Test
  @DisplayName("요약 문단 재생성에 실패하면 기존 요약 문단을 유지한다")
  void keepsPreviousSummaryWhenRegenerationFails() {
    SignalDigestInput first = input(TODAY_FROM, TODAY_TO, "first");
    llm.respondWithSummary("summary-1");
    generator.enroll(first);
    scheduler.runPass();

    llm.respondWithSummary("");
    generator.enroll(sameRange(first, "second"));
    scheduler.runPass();

    assertThat(summaryOf(first)).contains("summary-1");
  }

  @Test
  @DisplayName("요약 문단 생성 중 새로운 시그널이 접수되면 진행 중인 생성 작업의 결과를 저장한 뒤 최신 입력으로 다시 생성한다")
  void regeneratesWhenSignalArrivesDuringGeneration() {
    SignalDigestInput first = input(TODAY_FROM, TODAY_TO, "first");
    generator.enroll(first);
    SignalDigestGenerationLedger.ClaimedGeneration claim = ledger.claimDue(1).get(0);

    generator.enroll(sameRange(first, "second"));
    ledger.record(claim, new SignalDigestAttempt.Result("summary-1", GenerationOutcome.GENERATED));
    assertThat(summaryOf(first)).contains("summary-1");
    llm.respondWithSummary("summary-2");
    scheduler.runPass();

    assertThat(summaryOf(first)).contains("summary-2");
  }

  @Test
  @DisplayName("lease 만료 후 다시 claim된 경우 이전 claim의 결과를 무시한다")
  void discardsResultOfReclaimedAttempt() {
    SignalDigestInput input = input(TODAY_FROM, TODAY_TO, "first");
    generator.enroll(input);
    SignalDigestGenerationLedger.ClaimedGeneration expired = ledger.claimDue(1).get(0);
    expireLease(expired.id());
    SignalDigestGenerationLedger.ClaimedGeneration current = ledger.claimDue(1).get(0);

    ledger.record(expired, new SignalDigestAttempt.Result("stale", GenerationOutcome.GENERATED));
    assertThat(summaryOf(input)).isEmpty();
    ledger.record(current, new SignalDigestAttempt.Result("fresh", GenerationOutcome.GENERATED));

    assertThat(summaryOf(input)).contains("fresh");
  }

  @Test
  @DisplayName("생성 중에 워크스페이스가 삭제된 결과는 무시하고 다음 결과를 이어서 저장한다")
  void ignoresResultOfDeletedWorkspaceAndStoresTheNext() {
    SignalDigestInput deleted = input(TODAY_FROM, TODAY_TO, "first");
    SignalDigestInput remaining = input(TODAY_FROM, TODAY_TO, "second");
    generator.enroll(deleted);
    SignalDigestGenerationLedger.ClaimedGeneration deletedClaim = ledger.claimDue(1).get(0);
    generator.enroll(remaining);
    SignalDigestGenerationLedger.ClaimedGeneration remainingClaim = ledger.claimDue(1).get(0);
    entityManager
        .createNativeQuery("DELETE FROM workspaces WHERE id = :id")
        .setParameter("id", deleted.workspaceId())
        .executeUpdate();
    entityManager.clear();

    for (var claim : List.of(deletedClaim, remainingClaim)) {
      ledger.record(claim, new SignalDigestAttempt.Result("summary", GenerationOutcome.GENERATED));
    }

    assertThat(summaryOf(deleted)).isEmpty();
    assertThat(summaryOf(remaining)).contains("summary");
  }

  @Test
  @DisplayName("요약 대상 시간 범위가 종료되면 요약 문단을 생성하지 않고 `deadline_exceeded`로 종료한다")
  void closesEndedRangeWithoutGenerating() {
    SignalDigestInput input = input(PAST_FROM, PAST_TO, "first");
    enrolledBeforeRangeEnded(input);

    scheduler.runPass();

    assertThat(repository.findAll())
        .filteredOn(digest -> digest.getProjectId().equals(input.projectId()))
        .singleElement()
        .satisfies(digest -> {
          assertThat(digest.getCompletionReason()).isEqualTo("deadline_exceeded");
          assertThat(digest.getAttemptCount()).isZero();
        });
  }

  @ParameterizedTest
  @MethodSource("summaryLengths")
  @DisplayName("공백으로만 구성되지 않은 500자 이하의 요약 문단만 저장한다")
  void storesOnlyNonBlankSummaryWithinLimit(String summary, boolean stored) {
    SignalDigestInput input = input(TODAY_FROM, TODAY_TO, "first");
    llm.respondWithSummary(summary);

    generator.enroll(input);
    scheduler.runPass();

    assertThat(summaryOf(input).isPresent()).isEqualTo(stored);
  }

  @Test
  @DisplayName("정상적으로 생성이 완료되지 않은 LLM 응답은 요약 문단으로 저장하지 않는다")
  void doesNotStoreSummaryWhenFinishReasonIsNotStop() {
    SignalDigestInput input = input(TODAY_FROM, TODAY_TO, "first");
    llm.respondWithSummary("summary-1", "SAFETY");

    generator.enroll(input);
    scheduler.runPass();

    assertThat(summaryOf(input)).isEmpty();
  }

  static Stream<Arguments> summaryLengths() {
    return Stream.of(
        Arguments.of(" ", false),
        Arguments.of("a".repeat(SignalDigestPrompt.SUMMARY_MAX_LENGTH), true),
        Arguments.of("a".repeat(SignalDigestPrompt.SUMMARY_MAX_LENGTH + 1), false));
  }

  @Test
  @DisplayName("재시도를 모두 소진한 이후 새로운 입력이 접수되더라도 정해진 대기 시간이 지나기 전에는 생성을 재개하지 않는다")
  void delaysRegenerationAfterRetryExhausted() {
    SignalDigestInput first = input(TODAY_FROM, TODAY_TO, "first");
    generator.enroll(first);
    failUntilExhausted();
    llm.respondWithSummary("summary-after-outage");

    generator.enroll(sameRange(first, "second"));
    scheduler.runPass();

    assertThat(summaryOf(first)).isEmpty();
  }

  @Test
  @DisplayName("LLM 설정이 유효하지 않으면 생성 작업을 실행하지 않고 기존 생성 요청을 유지한다")
  void keepsPendingWithoutClaimWhenLlmConfigIsInvalid() {
    SignalDigestInput input = input(TODAY_FROM, TODAY_TO, "first");
    generator.enroll(input);
    llm.respondWithSummary("summary-1");
    LlmConfigStatus invalid = mock(LlmConfigStatus.class);
    when(invalid.valid()).thenReturn(false);

    new SignalDigestScheduler(ledger, executor, invalid, new SimpleMeterRegistry()).runPass();

    assertThat(repository.findAll())
        .filteredOn(digest -> digest.getProjectId().equals(input.projectId()))
        .singleElement()
        .satisfies(digest -> {
          assertThat(digest.getStatus()).isEqualTo("pending");
          assertThat(digest.getCompletionReason()).isNull();
        });
  }

  @ParameterizedTest
  @MethodSource("claimQueries")
  @DisplayName("생성 대상 조회 시 부분 인덱스를 사용할 수 있다")
  void claimIndexIsUsableForClaimPredicate(String sql, String index) {
    entityManager.createNativeQuery("SET LOCAL enable_seqscan = off").executeUpdate();

    @SuppressWarnings("unchecked")
    List<String> plan =
        entityManager.createNativeQuery("EXPLAIN " + sql).setParameter("limit", 10).getResultList();

    assertThat(String.join("\n", plan)).contains(index);
  }

  private static Stream<Arguments> claimQueries() {
    return Stream.of(
        Arguments.of(
            SignalDigestGenerationRepository.LOCK_DUE_PENDING_SQL,
            "idx_minsu_signal_digest_generations_pending_next_attempt"),
        Arguments.of(
            SignalDigestGenerationRepository.LOCK_EXPIRED_PROCESSING_SQL,
            "idx_minsu_signal_digest_generations_expired_lease"));
  }

  private Optional<String> summaryOf(SignalDigestInput input) {
    return reader.findByCoveredRange(
        input.workspaceId(), input.projectId(), input.coveredFrom(), input.coveredTo());
  }

  private void failUntilExhausted() {
    for (int attempt = 0; attempt < SignalDigestTestSettings.EXECUTION.maxAttempts(); attempt++) {
      SignalDigestGenerationLedger.ClaimedGeneration claim = ledger.claimDue(1).get(0);
      ledger.record(claim, SignalDigestAttempt.Result.failed(GenerationOutcome.PROVIDER_ERROR));
      makeDue(claim.id());
    }
  }

  private void makeDue(UUID id) {
    entityManager.flush();
    entityManager
        .createNativeQuery(
            "UPDATE minsu_signal_digest_generations SET next_attempt_at = NOW() - INTERVAL '1 minute'"
                + " WHERE id = :id AND status = 'pending'")
        .setParameter("id", id)
        .executeUpdate();
    entityManager.clear();
  }

  private void expireLease(UUID id) {
    entityManager.flush();
    entityManager
        .createNativeQuery(
            "UPDATE minsu_signal_digest_generations SET lease_expires_at = NOW() - INTERVAL '1 minute'"
                + " WHERE id = :id")
        .setParameter("id", id)
        .executeUpdate();
    entityManager.clear();
  }

  private void enrolledBeforeRangeEnded(SignalDigestInput input) {
    repository.insertIfAbsent(
        UUID.randomUUID(),
        input.workspaceId(),
        input.projectId(),
        input.coveredFrom(),
        input.coveredTo(),
        new MinsuJson().write(input.signals()),
        input.coveredFrom());
  }

  private SignalDigestInput input(Instant from, Instant to, String title) {
    return new SignalDigestInput(
        WorkspaceSeedSql.insertWorkspace(testEntityManager, "ws-" + UUID.randomUUID()),
        UUID.randomUUID(),
        from,
        to,
        signals(title));
  }

  private static SignalDigestInput sameRange(SignalDigestInput input, String title) {
    return new SignalDigestInput(
        input.workspaceId(),
        input.projectId(),
        input.coveredFrom(),
        input.coveredTo(),
        signals(title));
  }

  private static List<SignalDigestInput.Signal> signals(String title) {
    return List.of(new SignalDigestInput.Signal("risk", title, "description", null));
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Config {

    @Bean
    MinsuSignalDigestProperties signalDigestProperties() {
      return new MinsuSignalDigestProperties(true, SignalDigestTestSettings.EXECUTION);
    }

    @Bean
    MinsuJson minsuJson() {
      return new MinsuJson();
    }

    @Bean
    MeterRegistry meterRegistry() {
      return new SimpleMeterRegistry();
    }

    @Bean
    LlmConfigStatus llmConfigStatus() {
      LlmConfigStatus status = mock(LlmConfigStatus.class);
      when(status.valid()).thenReturn(true);
      when(status.providerTag()).thenReturn("google");
      when(status.modelTag()).thenReturn("model");
      return status;
    }

    @Bean
    ModelSelectionPolicy modelSelectionPolicy() {
      return useCase -> new ModelSelection(useCase, "google", "model", "project", "global");
    }

    @Bean
    SignalDigestPrompt signalDigestPrompt(MinsuJson json) {
      return new SignalDigestPrompt(json);
    }

    @Bean
    SignalDigestAttempt signalDigestAttempt(
        MinsuSignalDigestProperties properties,
        LlmConfigStatus llmStatus,
        ModelSelectionPolicy selectionPolicy,
        LlmClient llmClient,
        SignalDigestPrompt prompt,
        MinsuJson json,
        SignalDigestObservability observability) {
      return new SignalDigestAttempt(
          properties, llmStatus, selectionPolicy, llmClient, prompt, json, observability);
    }

    @Bean
    SignalDigestExecutor signalDigestExecutor(
        SignalDigestAttempt attempt,
        MinsuSignalDigestProperties properties,
        MeterRegistry meterRegistry) {
      return new SignalDigestExecutor(attempt, properties, meterRegistry);
    }

    @Bean
    SignalDigestObservability signalDigestObservability(
        MeterRegistry meterRegistry,
        MinsuSignalDigestProperties properties,
        LlmConfigStatus llmStatus) {
      return new SignalDigestObservability(
          meterRegistry, ObservationRegistry.NOOP, properties, llmStatus);
    }

    @Bean
    SignalDigestGenerationLedger signalDigestGenerationLedger(
        SignalDigestGenerationRepository repository,
        MinsuSignalDigestProperties properties,
        MinsuJson json,
        SignalDigestObservability observability) {
      return new SignalDigestGenerationLedger(repository, properties, json, observability);
    }

    @Bean
    DefaultSignalDigestGenerator defaultSignalDigestGenerator(
        SignalDigestGenerationRepository repository,
        MinsuSignalDigestProperties properties,
        MinsuJson json) {
      return new DefaultSignalDigestGenerator(repository, properties, json);
    }

    @Bean
    DefaultSignalDigestReader defaultSignalDigestReader(
        SignalDigestGenerationRepository repository) {
      return new DefaultSignalDigestReader(repository);
    }

    @Bean
    SignalDigestScheduler signalDigestScheduler(
        SignalDigestGenerationLedger ledger,
        SignalDigestExecutor executor,
        LlmConfigStatus llmStatus,
        MeterRegistry meterRegistry) {
      return new SignalDigestScheduler(ledger, executor, llmStatus, meterRegistry);
    }
  }
}
