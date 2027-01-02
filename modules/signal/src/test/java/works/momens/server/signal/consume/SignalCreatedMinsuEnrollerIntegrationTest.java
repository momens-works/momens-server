package works.momens.server.signal.consume;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.minsu.SignalDigestGenerator;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.minsu.SignalUrgencyEvaluator;
import works.momens.server.minsu.SignalUrgencyInput;
import works.momens.server.outbox.OutboxEventReader;
import works.momens.server.outbox.OutboxEventView;
import works.momens.server.signal.SignalReader;

@DataJpaTest(
    includeFilters =
        @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = SignalReader.class))
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, SignalCreatedMinsuEnroller.class})
class SignalCreatedMinsuEnrollerIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final UUID WORKSPACE_ID = UUID.randomUUID();
  private static final UUID PROJECT_ID = UUID.randomUUID();
  // 브리프의 하루는 한국 시간 기준 오전 6시부터 다음 날 오전 6시 전까지입니다.
  private static final Instant DEC_3_FROM = Instant.parse("2026-12-02T21:00:00Z");
  private static final Instant DEC_3_TO = Instant.parse("2026-12-03T21:00:00Z");

  @Autowired private SignalCreatedMinsuEnroller enroller;
  @Autowired private JdbcClient jdbcClient;

  @MockitoBean private OutboxEventReader outboxEventReader;
  @MockitoBean private SignalDigestGenerator signalDigestGenerator;
  @MockitoBean private SignalUrgencyEvaluator signalUrgencyEvaluator;

  @BeforeEach
  void insertWorkspace() {
    // 트랜잭션 없이 실행하는 테스트가 있어 커밋된 행을 직접 저장하고 정리합니다.
    jdbcClient
        .sql("INSERT INTO workspaces (id, name, slug) VALUES (?, '모먼스', ?)")
        .params(WORKSPACE_ID, "ws-" + WORKSPACE_ID)
        .update();
  }

  @BeforeEach
  void stubDefaults() {
    when(outboxEventReader.readAfter(anyLong(), any(), anyInt())).thenReturn(List.of());
    when(outboxEventReader.latestIdBefore(any())).thenReturn(0L);
  }

  @AfterEach
  void deleteCommittedRows() {
    jdbcClient.sql("DELETE FROM workspaces WHERE id = ?").param(WORKSPACE_ID).update();
    jdbcClient
        .sql("DELETE FROM signal_consumer_offsets WHERE consumer_name = ?")
        .param(SignalCreatedMinsuEnroller.CONSUMER_NAME)
        .update();
  }

  @Test
  @DisplayName("같은 프로젝트의 같은 날 시그널 이벤트 여러 건은 그날 삭제되지 않은 시그널 전체로 한 번 접수한다")
  void enrollsWholeLiveDayOnceForSameProjectDay() {
    UUID first = insertSignal("첫 시그널", Instant.parse("2026-12-03T01:00:00Z"), null);
    UUID second = insertSignal("둘째 시그널", Instant.parse("2026-12-03T02:00:00Z"), null);
    insertSignal("이벤트 없는 시그널", Instant.parse("2026-12-03T03:00:00Z"), null);
    insertSignal(
        "삭제된 시그널", Instant.parse("2026-12-03T04:00:00Z"), Instant.parse("2026-12-03T05:00:00Z"));
    stubEvents(signalCreated(1L, first), signalCreated(2L, second));

    enroller.enroll();

    assertThat(enrolledInputs())
        .containsExactly(
            new SignalDigestInput(
                WORKSPACE_ID,
                PROJECT_ID,
                DEC_3_FROM,
                DEC_3_TO,
                List.of(
                    digestSignal("이벤트 없는 시그널"), digestSignal("둘째 시그널"), digestSignal("첫 시그널"))));
  }

  @Test
  @DisplayName("한국 시간 오전 6시 이전에 생성된 시그널은 전날 범위로 접수한다")
  void enrollsSignalBeforeSixAmIntoPreviousDay() {
    UUID signal = insertSignal("새벽 시그널", Instant.parse("2026-12-02T20:59:59Z"), null);
    stubEvents(signalCreated(1L, signal));

    enroller.enroll();

    assertThat(enrolledInputs())
        .containsExactly(
            new SignalDigestInput(
                WORKSPACE_ID,
                PROJECT_ID,
                Instant.parse("2026-12-01T21:00:00Z"),
                DEC_3_FROM,
                List.of(digestSignal("새벽 시그널"))));
  }

  @Test
  @DisplayName("시그널 생성 이외의 이벤트로는 요약 문단 생성과 시급도 평가를 요청하지 않는다")
  void skipsEventsOtherThanSignalCreated() {
    UUID signal = insertSignal("처리된 시그널", Instant.parse("2026-12-03T01:00:00Z"), null);
    stubEvents(
        signalEvent(1L, signal, "signal.dismissed"),
        signalEvent(2L, signal, "signal.converted_to_task"));

    enroller.enroll();

    assertThat(enrolledInputs()).isEmpty();
    verifyNoInteractions(signalUrgencyEvaluator);
  }

  @Test
  @DisplayName("생성된 시그널마다 한국 시간의 생성 시각과 근거를 포함해 시급도 평가를 접수한다")
  void enrollsUrgencyForEachSignal() {
    UUID first = insertSignal("첫 시그널", Instant.parse("2026-12-03T01:00:00Z"), null);
    UUID second = insertSignal("둘째 시그널", Instant.parse("2026-12-03T02:00:00Z"), null);
    jdbcClient
        .sql(
            "INSERT INTO signal_evidence (workspace_id, signal_id, source_ref_id, sort_order,"
                + " target, \"change\", impact) VALUES (?, ?, ?, 0, '대상', '변화', '영향')")
        .params(WORKSPACE_ID, first, UUID.randomUUID())
        .update();
    stubEvents(signalCreated(1L, first), signalCreated(2L, second));

    enroller.enroll();

    verify(signalUrgencyEvaluator)
        .enroll(
            urgencyInput(
                first,
                "2026-12-03T10:00:00+09:00",
                "첫 시그널",
                List.of(new SignalUrgencyInput.Evidence("대상", "변화", "영향"))));
    verify(signalUrgencyEvaluator)
        .enroll(urgencyInput(second, "2026-12-03T11:00:00+09:00", "둘째 시그널", List.of()));
  }

  private static SignalUrgencyInput urgencyInput(
      UUID signalId, String createdAt, String title, List<SignalUrgencyInput.Evidence> evidence) {
    return new SignalUrgencyInput(
        WORKSPACE_ID,
        signalId,
        new SignalUrgencyInput.Signal(
            OffsetDateTime.parse(createdAt),
            "risk",
            title,
            title + " 설명",
            title + " 영향",
            evidence));
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName("요약 문단 생성 요청 접수에 실패하면 소비 위치를 유지하고, 재시도에 성공하면 소비 위치를 갱신한다")
  void reEnrollsSameInputAfterEnrollFailure() {
    jdbcClient
        .sql("INSERT INTO signal_consumer_offsets (consumer_name, last_outbox_id) VALUES (?, 0)")
        .param(SignalCreatedMinsuEnroller.CONSUMER_NAME)
        .update();
    UUID signal = insertSignal("실패 후 재시도", Instant.parse("2026-12-03T01:00:00Z"), null);
    stubEvents(signalCreated(1L, signal));
    doThrow(new IllegalStateException("enroll failed"))
        .doNothing()
        .when(signalDigestGenerator)
        .enroll(any());

    assertThatThrownBy(() -> enroller.enroll()).isInstanceOf(IllegalStateException.class);
    assertThat(lastOutboxId()).isZero();
    enroller.enroll();
    assertThat(lastOutboxId()).isEqualTo(1L);

    SignalDigestInput expected =
        new SignalDigestInput(
            WORKSPACE_ID, PROJECT_ID, DEC_3_FROM, DEC_3_TO, List.of(digestSignal("실패 후 재시도")));
    assertThat(enrolledInputs()).containsExactly(expected, expected);
  }

  private UUID insertSignal(String title, Instant createdAt, Instant deletedAt) {
    UUID signalId = UUID.randomUUID();
    jdbcClient
        .sql(
            "INSERT INTO signals (id, workspace_id, project_id, type, title, description, impact,"
                + " created_at, deleted_at) VALUES (?, ?, ?, 'risk', ?, ?, ?, ?, ?)")
        .params(
            signalId,
            WORKSPACE_ID,
            PROJECT_ID,
            title,
            title + " 설명",
            title + " 영향",
            Timestamp.from(createdAt),
            deletedAt == null ? null : Timestamp.from(deletedAt))
        .update();
    return signalId;
  }

  private static SignalDigestInput.Signal digestSignal(String title) {
    return new SignalDigestInput.Signal("risk", title, title + " 설명", title + " 영향");
  }

  private void stubEvents(OutboxEventView... events) {
    when(outboxEventReader.readAfter(eq(0L), any(), anyInt())).thenReturn(List.of(events));
  }

  private static OutboxEventView signalCreated(long id, UUID signalId) {
    return signalEvent(id, signalId, "signal.created");
  }

  private static OutboxEventView signalEvent(long id, UUID signalId, String eventType) {
    return new OutboxEventView(
        id, WORKSPACE_ID, "signal", signalId.toString(), eventType, Instant.now());
  }

  private long lastOutboxId() {
    return jdbcClient
        .sql("SELECT last_outbox_id FROM signal_consumer_offsets WHERE consumer_name = ?")
        .param(SignalCreatedMinsuEnroller.CONSUMER_NAME)
        .query(Long.class)
        .single();
  }

  private List<SignalDigestInput> enrolledInputs() {
    ArgumentCaptor<SignalDigestInput> captor = ArgumentCaptor.forClass(SignalDigestInput.class);
    verify(signalDigestGenerator, atLeast(0)).enroll(captor.capture());
    return captor.getAllValues();
  }
}
