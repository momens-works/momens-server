package works.momens.server.signal.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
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
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.minsu.SignalUrgency;
import works.momens.server.minsu.SignalUrgencyReader;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.signal.SignalListPage;
import works.momens.server.signal.SignalListService;
import works.momens.server.signal.SignalListStatus;
import works.momens.server.signal.SignalSort;
import works.momens.server.signal.SignalSummary;
import works.momens.server.signal.SignalSummaryPage;
import works.momens.server.signal.SignalType;
import works.momens.server.source.SourceRefReader;
import works.momens.server.source.SourceRefView;
import works.momens.server.workspace.WorkspaceSeedSql;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

/**
 * Signal 목록 서비스 검증.
 *
 * <p>접근 검사(project와 workspace public API는 mock)와 미처리 조회, 당일 범위 조회를 실제 PostgreSQL Testcontainers로
 * 확인합니다. Signal 엔티티는 {@code @Immutable}이라 fixture는 네이티브 SQL로 삽입합니다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(SignalListServiceImpl.class)
class SignalListServiceImplTest extends AbstractPostgresIntegrationTest {

  @Autowired private SignalListService signalListService;
  @Autowired private TestEntityManager entityManager;

  private UUID workspaceId;

  @BeforeEach
  void insertWorkspace() {
    workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "ws-" + UUID.randomUUID());
  }

  @MockitoBean private ProjectReader projectReader;
  @MockitoBean private WorkspaceMembershipReader workspaceMembershipReader;
  @MockitoBean private SourceRefReader sourceRefReader;
  @MockitoBean private SignalUrgencyReader signalUrgencyReader;

  private static final UUID PROJECT_ID = UUID.randomUUID();
  private static final UUID CALLER_ID = UUID.randomUUID();
  // 페이지 동작을 검증하는 테스트는 시드한 Signal을 모두 담도록 넓은 범위를 쓴다.
  private static final Instant WIDE_FROM = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant WIDE_TO = Instant.parse("2027-01-01T00:00:00Z");

  @Test
  @DisplayName("project가 없으면 PROJECT_NOT_FOUND를 던진다")
  void throwsProjectNotFoundWhenProjectMissing() {
    when(projectReader.workspaceIdOf(PROJECT_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() ->
            signalListService.listByStatus(
                PROJECT_ID,
                CALLER_ID,
                SignalListStatus.UNPROCESSED,
                null,
                SignalSort.LATEST,
                null,
                5))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ProjectErrorCode.PROJECT_NOT_FOUND);
  }

  @Test
  @DisplayName("workspace 멤버가 아니면 AUTH_FORBIDDEN을 던진다")
  void throwsForbiddenWhenCallerIsNotMember() {
    when(projectReader.workspaceIdOf(PROJECT_ID)).thenReturn(Optional.of(workspaceId));
    when(workspaceMembershipReader.roleOf(workspaceId, CALLER_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() ->
            signalListService.listByStatus(
                PROJECT_ID,
                CALLER_ID,
                SignalListStatus.UNPROCESSED,
                null,
                SignalSort.LATEST,
                null,
                5))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_FORBIDDEN);
  }

  @Test
  @DisplayName("처리되지 않은 Signal을 cursor pagination으로 최신순 조회하고, 처리된 Signal은 제외한다")
  void pagesUnprocessedSignalsByCursor() {
    allowMember();
    UUID oldest =
        insertSignal(
            "risk",
            "두 번째 페이지의 가장 오래된 미처리 시그널",
            "요약 필드 매핑 확인용 영향",
            "요약 필드 매핑 확인용 Minsu 제안",
            Instant.parse("2026-07-01T00:00:00Z"));
    UUID middle =
        insertSignal(
            "change", "첫 번째 페이지의 두 번째 미처리 시그널", null, null, Instant.parse("2026-07-02T00:00:00Z"));
    UUID processed =
        insertSignal(
            "decision", "삭제되어 목록에서 제외되는 시그널", null, null, Instant.parse("2026-07-03T00:00:00Z"));
    insertAction(processed);
    UUID newest =
        insertSignal(
            "question",
            "첫 번째 페이지의 첫 번째 미처리 시그널",
            null,
            null,
            Instant.parse("2026-07-04T00:00:00Z"));

    SignalListPage first =
        signalListService.listByStatus(
            PROJECT_ID, CALLER_ID, SignalListStatus.UNPROCESSED, null, SignalSort.LATEST, null, 2);
    assertThat(idsOf(first)).containsExactly(newest, middle);
    assertThat(first.unprocessedCount()).isEqualTo(3);
    assertThat(first.nextCursor()).isNotNull();

    SignalListPage second =
        signalListService.listByStatus(
            PROJECT_ID,
            CALLER_ID,
            SignalListStatus.UNPROCESSED,
            null,
            SignalSort.LATEST,
            first.nextCursor(),
            2);
    assertThat(second.items())
        .extracting(SignalListPage.Item::summary)
        .containsExactly(
            new SignalSummary(
                oldest,
                "risk",
                "두 번째 페이지의 가장 오래된 미처리 시그널",
                "요약 필드 매핑 확인용 영향",
                "요약 필드 매핑 확인용 Minsu 제안"));
    assertThat(second.nextCursor()).isNull();
    assertThat(second.unprocessedCount()).isEqualTo(3);
  }

  @Test
  @DisplayName("type을 지정하면 다음 페이지에도 같은 type만 담고, 미처리 수는 전체를 센다")
  void filtersUnprocessedByTypeAcrossPages() {
    allowMember();
    UUID older = insertSignal("risk", "위험 1", null, null, Instant.parse("2026-07-01T00:00:00Z"));
    insertSignal("change", "변화", null, null, Instant.parse("2026-07-02T00:00:00Z"));
    UUID newer = insertSignal("risk", "위험 2", null, null, Instant.parse("2026-07-03T00:00:00Z"));
    insertSignal("question", "질문", null, null, Instant.parse("2026-07-04T00:00:00Z"));

    SignalListPage first =
        signalListService.listByStatus(
            PROJECT_ID,
            CALLER_ID,
            SignalListStatus.UNPROCESSED,
            SignalType.RISK,
            SignalSort.LATEST,
            null,
            1);
    SignalListPage second =
        signalListService.listByStatus(
            PROJECT_ID,
            CALLER_ID,
            SignalListStatus.UNPROCESSED,
            SignalType.RISK,
            SignalSort.LATEST,
            first.nextCursor(),
            1);

    assertThat(idsOf(first)).containsExactly(newer);
    assertThat(idsOf(second)).containsExactly(older);
    assertThat(second.nextCursor()).isNull();
    assertThat(first.unprocessedCount()).isEqualTo(4);
  }

  @Test
  @DisplayName("오래된 순으로 끝까지 조회하면 생성 시각이 같은 Signal도 빠지거나 겹치지 않는다")
  void pagesUnprocessedOldestFirstWithoutGaps() {
    allowMember();
    Instant sameInstant = Instant.parse("2026-07-02T00:00:00Z");
    UUID newest = insertSignal("risk", "최신", null, null, Instant.parse("2026-07-03T00:00:00Z"));
    List<UUID> tied =
        Stream.of("동률 A", "동률 B", "동률 C")
            .map(title -> insertSignal("risk", title, null, null, sameInstant))
            .sorted(Comparator.comparing(UUID::toString))
            .toList();
    UUID oldest = insertSignal("risk", "최고령", null, null, Instant.parse("2026-07-01T00:00:00Z"));

    List<UUID> collected = new ArrayList<>();
    String cursor = null;
    do {
      SignalListPage page =
          signalListService.listByStatus(
              PROJECT_ID,
              CALLER_ID,
              SignalListStatus.UNPROCESSED,
              null,
              SignalSort.OLDEST,
              cursor,
              2);
      collected.addAll(idsOf(page));
      cursor = page.nextCursor();
    } while (cursor != null);

    assertThat(collected).containsExactly(oldest, tied.get(0), tied.get(1), tied.get(2), newest);
  }

  @Test
  @DisplayName("근거의 출처는 표시 순서대로 중복 없이 담고, 근거 수에서 원본이 없는 근거를 제외한다")
  void summarizesEvidencePerSignal() {
    allowMember();
    UUID bare = insertSignal("risk", "근거 없음", null, null, Instant.parse("2026-07-01T00:00:00Z"));
    UUID backed = insertSignal("risk", "근거 있음", null, null, Instant.parse("2026-07-02T00:00:00Z"));
    UUID slack1 = UUID.randomUUID();
    UUID figma = UUID.randomUUID();
    UUID slack2 = UUID.randomUUID();
    insertEvidence(backed, figma, 1);
    insertEvidence(backed, slack1, 0);
    insertEvidence(backed, slack2, 2);
    insertEvidence(backed, UUID.randomUUID(), 3);
    when(sourceRefReader.findByIds(eq(workspaceId), any()))
        .thenReturn(
            List.of(
                sourceRef(figma, "figma"), sourceRef(slack2, "slack"), sourceRef(slack1, "slack")));

    SignalListPage page =
        signalListService.listByStatus(
            PROJECT_ID, CALLER_ID, SignalListStatus.UNPROCESSED, null, SignalSort.LATEST, null, 5);

    assertThat(idsOf(page)).containsExactly(backed, bare);
    assertThat(page.items().get(0).createdAt()).isEqualTo(Instant.parse("2026-07-02T00:00:00Z"));
    assertThat(page.items().get(0).sources()).containsExactly("slack", "figma");
    assertThat(page.items().get(0).evidenceCount()).isEqualTo(3);
    assertThat(page.items().get(1).sources()).isEmpty();
    assertThat(page.items().get(1).evidenceCount()).isZero();
  }

  @Test
  @DisplayName("커서 페이지로 범위 안 Signal을 최신순으로 나눠 반환한다")
  void pagesSignalsByCursor() {
    allowMember();
    UUID oldest = insertSignal("risk", "가장 오래됨", null, null, Instant.parse("2026-07-01T00:00:00Z"));
    UUID middle = insertSignal("decision", "중간", null, null, Instant.parse("2026-07-02T00:00:00Z"));
    UUID newest =
        insertSignal("question", "가장 최신", null, null, Instant.parse("2026-07-03T00:00:00Z"));

    SignalSummaryPage first =
        signalListService.listByCreatedRange(
            PROJECT_ID,
            CALLER_ID,
            List.of("risk", "decision", "question"),
            WIDE_FROM,
            WIDE_TO,
            null,
            2);
    assertThat(first.items()).extracting(SignalSummary::id).containsExactly(newest, middle);
    assertThat(first.nextCursor()).isNotNull();

    SignalSummaryPage second =
        signalListService.listByCreatedRange(
            PROJECT_ID,
            CALLER_ID,
            List.of("risk", "decision", "question"),
            WIDE_FROM,
            WIDE_TO,
            first.nextCursor(),
            2);
    assertThat(second.items()).extracting(SignalSummary::id).containsExactly(oldest);
    assertThat(second.nextCursor()).isNull();
  }

  @Test
  @DisplayName("생성 시각이 같으면 id 내림차순으로 페이지 순서를 고정한다")
  void breaksCreatedAtTieByIdAcrossPages() {
    allowMember();
    Instant sameInstant = Instant.parse("2026-07-01T00:00:00Z");
    UUID a = insertSignal("risk", "동률 A", null, null, sameInstant);
    UUID b = insertSignal("risk", "동률 B", null, null, sameInstant);
    // PostgreSQL uuid 정렬(바이트 순서)과 같은 canonical hex 내림차순이 기대 순서다.
    List<UUID> expected =
        Stream.of(a, b).sorted((x, y) -> y.toString().compareTo(x.toString())).toList();

    SignalSummaryPage first =
        signalListService.listByCreatedRange(
            PROJECT_ID, CALLER_ID, List.of("risk"), WIDE_FROM, WIDE_TO, null, 1);
    SignalSummaryPage second =
        signalListService.listByCreatedRange(
            PROJECT_ID, CALLER_ID, List.of("risk"), WIDE_FROM, WIDE_TO, first.nextCursor(), 1);

    assertThat(first.items()).extracting(SignalSummary::id).containsExactly(expected.get(0));
    assertThat(second.items()).extracting(SignalSummary::id).containsExactly(expected.get(1));
    assertThat(second.nextCursor()).isNull();
  }

  @Test
  @DisplayName("type 목록이 null이면 type을 가리지 않고 전체를 조회한다")
  void returnsAllTypesWhenTypesNull() {
    allowMember();
    UUID decision =
        insertSignal("decision", "결정", null, null, Instant.parse("2026-07-01T00:00:00Z"));
    UUID change = insertSignal("change", "VOC", null, null, Instant.parse("2026-07-02T00:00:00Z"));

    SignalSummaryPage page =
        signalListService.listByCreatedRange(
            PROJECT_ID, CALLER_ID, null, WIDE_FROM, WIDE_TO, null, 10);

    assertThat(page.items()).extracting(SignalSummary::id).containsExactly(change, decision);
  }

  @Test
  @DisplayName("범위 안이면 처리된 Signal도 담고, 넘긴 type만 담는다")
  void includesProcessedInRangeAndFiltersByType() {
    allowMember();
    UUID decision =
        insertSignal("decision", "결정", null, null, Instant.parse("2026-07-01T00:00:00Z"));
    insertSignal("change", "VOC", null, null, Instant.parse("2026-07-02T00:00:00Z"));
    UUID processed =
        insertSignal("decision", "전환됨", null, null, Instant.parse("2026-07-03T00:00:00Z"));
    insertAction(processed);

    SignalSummaryPage page =
        signalListService.listByCreatedRange(
            PROJECT_ID, CALLER_ID, List.of("decision"), WIDE_FROM, WIDE_TO, null, 10);

    // 처리(전환)된 decision도 범위 안이면 포함된다. 이게 시그널 탭 조회와의 핵심 차이다.
    assertThat(page.items()).extracting(SignalSummary::id).containsExactly(processed, decision);
    assertThat(page.nextCursor()).isNull();
  }

  @Test
  @DisplayName("범위 밖(어제, 내일)과 소프트 삭제된 Signal은 제외한다")
  void excludesOutOfRangeAndDeleted() {
    allowMember();
    Instant from = Instant.parse("2026-07-10T00:00:00Z");
    Instant toExclusive = Instant.parse("2026-07-11T00:00:00Z");
    insertSignal("risk", "어제", null, null, Instant.parse("2026-07-09T23:59:59Z"));
    UUID inRange = insertSignal("risk", "당일", null, null, Instant.parse("2026-07-10T12:00:00Z"));
    insertSignal("risk", "끝 경계", null, null, toExclusive);
    insertDeletedSignal("risk", "당일 삭제", Instant.parse("2026-07-10T13:00:00Z"));

    SignalSummaryPage page =
        signalListService.listByCreatedRange(
            PROJECT_ID, CALLER_ID, null, from, toExclusive, null, 10);

    assertThat(page.items()).extracting(SignalSummary::id).containsExactly(inRange);
  }

  @Test
  @DisplayName("페이지 크기가 상한(50)을 넘으면 상한으로 줄여 조회한다")
  void coercesPageSizeDownToMax() {
    allowMember();
    Instant base = Instant.parse("2026-07-01T00:00:00Z");
    for (int i = 0; i < 51; i++) {
      insertSignal("risk", "시그널 " + i, null, null, base.plusSeconds(i));
    }

    SignalSummaryPage page =
        signalListService.listByCreatedRange(
            PROJECT_ID, CALLER_ID, List.of("risk"), WIDE_FROM, WIDE_TO, null, 100);

    assertThat(page.items()).hasSize(50);
    assertThat(page.nextCursor()).isNotNull();
  }

  @Test
  @DisplayName("1 미만 limit은 COMMON_VALIDATION_FAILED로 실패한다")
  void throwsValidationFailedForLimitBelowOne() {
    allowMember();

    assertThatThrownBy(() ->
            signalListService.listByCreatedRange(
                PROJECT_ID, CALLER_ID, List.of("risk"), WIDE_FROM, WIDE_TO, null, 0))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.COMMON_VALIDATION_FAILED);
  }

  @Test
  @DisplayName("형식이 잘못된 커서는 COMMON_VALIDATION_FAILED로 실패한다")
  void throwsValidationFailedForMalformedCursor() {
    allowMember();

    assertThatThrownBy(() ->
            signalListService.listByCreatedRange(
                PROJECT_ID, CALLER_ID, List.of("risk"), WIDE_FROM, WIDE_TO, "not-a-cursor", 3))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.COMMON_VALIDATION_FAILED);
  }

  @Test
  @DisplayName("범위 안 Signal 개수를 type별로 집계하고 처리된 것도 포함한다")
  void countsByTypeInRangeIncludingProcessed() {
    allowMember();
    insertSignal("decision", "결정 1", null, null, Instant.parse("2026-07-01T00:00:00Z"));
    insertSignal("decision", "결정 2", null, null, Instant.parse("2026-07-02T00:00:00Z"));
    insertSignal("change", "VOC", null, null, Instant.parse("2026-07-03T00:00:00Z"));
    UUID processed = insertSignal("risk", "전환됨", null, null, Instant.parse("2026-07-04T00:00:00Z"));
    insertAction(processed);

    // 처리된 risk도 범위 안이면 개수에 포함된다.
    assertThat(signalListService.countByCreatedRange(PROJECT_ID, CALLER_ID, WIDE_FROM, WIDE_TO))
        .containsOnly(Map.entry("decision", 2L), Map.entry("change", 1L), Map.entry("risk", 1L));
  }

  @Test
  @DisplayName("검토 완료 목록은 검토하거나 전환한 Signal만 담고, 삭제한 Signal은 어느 개수에도 세지 않는다")
  void listsReviewedSignalsWithoutDismissed() {
    allowMember();
    insertSignal("risk", "미처리", null, null, Instant.parse("2026-07-01T00:00:00Z"));
    UUID reviewed = insertSignal("risk", "검토", null, null, Instant.parse("2026-07-02T00:00:00Z"));
    UUID converted =
        insertSignal("change", "전환", null, null, Instant.parse("2026-07-03T00:00:00Z"));
    UUID dismissed = insertSignal("risk", "삭제", null, null, Instant.parse("2026-07-04T00:00:00Z"));
    insertAction(reviewed, "review");
    insertAction(converted, "convert_to_task");
    insertAction(dismissed, "dismiss");

    SignalListPage all =
        signalListService.listByStatus(
            PROJECT_ID, CALLER_ID, SignalListStatus.REVIEWED, null, SignalSort.LATEST, null, 5);
    SignalListPage risks =
        signalListService.listByStatus(
            PROJECT_ID,
            CALLER_ID,
            SignalListStatus.REVIEWED,
            SignalType.RISK,
            SignalSort.LATEST,
            null,
            5);

    assertThat(idsOf(all)).containsExactly(converted, reviewed);
    assertThat(idsOf(risks)).containsExactly(reviewed);
    assertThat(risks.unprocessedCount()).isEqualTo(1);
    assertThat(risks.reviewedCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("시급도순은 높은 시급도부터 담고, 평가되지 않은 Signal은 보통으로 보며, 같은 시급도는 최신순으로 정렬한다")
  void pagesByUrgencyThenLatest() {
    allowMember();
    UUID high = insertSignal("risk", "높음", null, null, Instant.parse("2026-07-01T00:00:00Z"));
    UUID medium = insertSignal("risk", "보통", null, null, Instant.parse("2026-07-02T00:00:00Z"));
    UUID unevaluated =
        insertSignal("risk", "평가 전", null, null, Instant.parse("2026-07-03T00:00:00Z"));
    UUID low = insertSignal("risk", "낮음", null, null, Instant.parse("2026-07-04T00:00:00Z"));
    when(signalUrgencyReader.findBySignalIds(eq(workspaceId), any()))
        .thenReturn(
            Map.of(high, SignalUrgency.HIGH, medium, SignalUrgency.MEDIUM, low, SignalUrgency.LOW));

    List<UUID> collected = new ArrayList<>();
    String cursor = null;
    do {
      SignalListPage page = listByUrgency(cursor);
      collected.addAll(idsOf(page));
      cursor = page.nextCursor();
    } while (cursor != null);

    assertThat(collected).containsExactly(high, unevaluated, medium, low);
  }

  @Test
  @DisplayName("다른 정렬에서 받은 커서를 시급도순에 보내면 COMMON_VALIDATION_FAILED로 실패한다")
  void rejectsCursorOfOtherSort() {
    allowMember();
    insertSignal("risk", "하나", null, null, Instant.parse("2026-07-01T00:00:00Z"));
    insertSignal("risk", "둘", null, null, Instant.parse("2026-07-02T00:00:00Z"));
    String latestCursor =
        signalListService
            .listByStatus(
                PROJECT_ID,
                CALLER_ID,
                SignalListStatus.UNPROCESSED,
                null,
                SignalSort.LATEST,
                null,
                1)
            .nextCursor();

    assertThatThrownBy(() -> listByUrgency(latestCursor))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.COMMON_VALIDATION_FAILED);
  }

  private SignalListPage listByUrgency(String cursor) {
    return signalListService.listByStatus(
        PROJECT_ID, CALLER_ID, SignalListStatus.UNPROCESSED, null, SignalSort.URGENCY, cursor, 1);
  }

  private static List<UUID> idsOf(SignalListPage page) {
    return page.items().stream().map(item -> item.summary().id()).toList();
  }

  private static SourceRefView sourceRef(UUID id, String sourceType) {
    return new SourceRefView(id, sourceType, null, null, null, null, null);
  }

  private void insertEvidence(UUID signalId, UUID sourceRefId, int sortOrder) {
    entityManager
        .getEntityManager()
        .createNativeQuery(
            "INSERT INTO signal_evidence (workspace_id, signal_id, source_ref_id, sort_order)"
                + " VALUES (?1, ?2, ?3, ?4)")
        .setParameter(1, workspaceId)
        .setParameter(2, signalId)
        .setParameter(3, sourceRefId)
        .setParameter(4, sortOrder)
        .executeUpdate();
    entityManager.clear();
  }

  private void allowMember() {
    when(projectReader.workspaceIdOf(PROJECT_ID)).thenReturn(Optional.of(workspaceId));
    when(workspaceMembershipReader.roleOf(workspaceId, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
  }

  private UUID insertSignal(
      String type, String title, String impact, String minsuSuggestion, Instant createdAt) {
    UUID id = UUID.randomUUID();
    entityManager
        .getEntityManager()
        .createNativeQuery(
            "INSERT INTO signals (id, workspace_id, project_id, type, title, description, impact,"
                + " minsu_suggestion, created_at) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)")
        .setParameter(1, id)
        .setParameter(2, workspaceId)
        .setParameter(3, PROJECT_ID)
        .setParameter(4, type)
        .setParameter(5, title)
        .setParameter(6, "본문")
        .setParameter(7, impact)
        .setParameter(8, minsuSuggestion)
        .setParameter(9, createdAt)
        .executeUpdate();
    entityManager.clear();
    return id;
  }

  private void insertDeletedSignal(String type, String title, Instant createdAt) {
    UUID id = insertSignal(type, title, null, null, createdAt);
    entityManager
        .getEntityManager()
        .createNativeQuery("UPDATE signals SET deleted_at = ?1 WHERE id = ?2")
        .setParameter(1, createdAt)
        .setParameter(2, id)
        .executeUpdate();
    entityManager.clear();
  }

  private void insertAction(UUID signalId) {
    insertAction(signalId, "dismiss");
  }

  private void insertAction(UUID signalId, String actionType) {
    entityManager
        .getEntityManager()
        .createNativeQuery(
            "INSERT INTO signal_actions (id, workspace_id, signal_id, action_type,"
                + " processed_by_user_id) VALUES (?1, ?2, ?3, ?4, ?5)")
        .setParameter(1, UUID.randomUUID())
        .setParameter(2, workspaceId)
        .setParameter(3, signalId)
        .setParameter(4, actionType)
        .setParameter(5, UUID.randomUUID())
        .executeUpdate();
    entityManager.clear();
  }
}
