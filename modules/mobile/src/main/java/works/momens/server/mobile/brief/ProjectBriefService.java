package works.momens.server.mobile.brief;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.CursorPageParams;
import works.momens.server.minsu.SignalDigestReader;
import works.momens.server.mobile.MobileClock;
import works.momens.server.mobile.MobileTaskPriority;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.core.ProjectSnapshot;
import works.momens.server.project.task.BoardTask;
import works.momens.server.project.task.TaskProgressReader;
import works.momens.server.project.task.TaskReader;
import works.momens.server.signal.BriefDay;
import works.momens.server.signal.SignalListService;
import works.momens.server.signal.SignalSummary;
import works.momens.server.signal.SignalSummaryPage;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;

/**
 * 모바일 브리프 조회 결과를 구성하는 서비스입니다. 프로젝트 정보를 조합하여 워크스페이스 멤버에게 제공하며, 각 도메인의 정책은 해당 도메인에서 관리합니다.
 *
 * <p>project 조회 결과가 workspace id를 포함하므로(태스크 상세와 같은 방식) project가 있는지 확인한 뒤 workspace를 따로 조회하지 않고 바로
 * 멤버십을 검사합니다. signal 목록 서비스도 자체적으로 접근을 검사해 브리프의 검사와 일부 겹치지만, 단순 조회 수준이라 그대로 두었습니다.
 *
 * <p>브리프는 오늘의 브리프라 그날 생성된 시그널을 처리 여부와 무관하게 봅니다(MOM-81). 시그널 요약 필터 칩(당일 시그널의 type으로 데이터 기반 구성, 라벨과
 * 정렬), 페이지 기본 크기, 현재 우선순위 구성(후보 상태와 정렬, 상위 4개)은 모바일 조합 규칙이므로 이 서비스와 {@link SignalTypeLabel}, {@link
 * MobileTaskPriority}가 소유합니다.
 */
@Service
@RequiredArgsConstructor
class ProjectBriefService {

  /** 타입 칩 정렬. 라벨 글자수 오름차순, 같으면 라벨 알파벳순입니다. All 칩은 정렬에서 빼고 맨 앞에 둡니다. */
  private static final Comparator<MobileBrief.FilterCount> CHIP_ORDER =
      Comparator.comparingInt((MobileBrief.FilterCount chip) -> chip.label().length())
          .thenComparing(MobileBrief.FilterCount::label);

  /** 현재 우선순위 후보 상태. 진행 중인 todo와 in_progress만 담고 backlog와 완료 상태는 제외합니다. */
  private static final List<String> PRIORITY_STATUSES = List.of("todo", "in_progress");

  /**
   * 우선순위 정렬 기준입니다. {@link MobileTaskPriority}에 정의된 표시 순서에 따라 urgent를 가장 먼저 배치합니다. 우선순위가 같으면 생성 시각
   * 오름차순으로 정렬하고, 생성 시각까지 같으면 id 오름차순으로 정렬합니다. id 비교는 canonical hex 문자열로 합니다. PostgreSQL uuid 정렬(바이트
   * 순서)과 같아서 저장소 정렬과 어긋나지 않습니다(signal 커서와 같은 이유).
   */
  private static final Comparator<BoardTask> PRIORITY_ORDER =
      Comparator.comparing(BoardTask::priority, MobileTaskPriority.displayOrder())
          .thenComparing(BoardTask::createdAt)
          .thenComparing(task -> task.id().toString());

  private final ProjectReader projectReader;
  private final WorkspaceMembershipReader workspaceMembershipReader;
  private final SignalListService signalListService;
  private final SignalDigestReader signalDigestReader;
  private final TaskReader taskReader;
  private final TaskProgressReader taskProgressReader;
  private final MobileClock mobileClock;

  @Transactional(readOnly = true)
  public MobileBrief getBrief(UUID projectId, UUID userId) {
    ProjectSnapshot snapshot =
        projectReader
            .findSnapshot(projectId)
            .orElseThrow(() ->
                new BusinessException(
                    ProjectErrorCode.PROJECT_NOT_FOUND,
                    Map.of("project_id", projectId.toString())));
    if (workspaceMembershipReader.roleOf(snapshot.workspaceId(), userId).isEmpty()) {
      throw new BusinessException(
          CommonErrorCode.AUTH_FORBIDDEN, Map.of("project_id", projectId.toString()));
    }
    int progress =
        taskProgressReader
            .progressOf(projectId)
            .orElseThrow(() ->
                new BusinessException(
                    ProjectErrorCode.PROJECT_NOT_FOUND,
                    Map.of("project_id", projectId.toString())));
    // 브리프는 오늘의 브리프라 그날 온 시그널을 처리 여부와 무관하게 센다(MOM-81).
    LocalDate anchor = BriefDay.today(mobileClock.clock());
    BriefDay.Range today = BriefDay.rangeOf(anchor);
    Map<String, Long> countsByType =
        signalListService.countByCreatedRange(projectId, userId, today.from(), today.toExclusive());
    SignalSummaryPage firstPage =
        signalListService.listByCreatedRange(
            projectId,
            userId,
            null,
            today.from(),
            today.toExclusive(),
            null,
            MobileBrief.SIGNAL_SUMMARY_PAGE_SIZE);
    // 요약 문단은 시그널과 같은 하루 범위로 조회한다. 기준이 갈리면 어제 문단이 오늘 목록 위에 붙는다.
    // 시그널 삭제는 요약 문단의 재생성 조건에 포함되지 않으므로,
    // 당일 시그널이 모두 삭제된 경우에는 삭제된 시그널의 내용이 노출되지 않도록 기존 요약 문단을 제공하지 않습니다.
    String digest =
        countsByType.isEmpty()
            ? null
            : signalDigestReader
                .findByCoveredRange(
                    snapshot.workspaceId(), projectId, today.from(), today.toExclusive())
                .orElse(null);
    return new MobileBrief(
        snapshot,
        progress,
        digest,
        toFilterCounts(countsByType),
        toItems(firstPage.items()),
        nextCursor(anchor, firstPage),
        toPriorities(taskReader.listTasksByStatus(projectId, PRIORITY_STATUSES)));
  }

  @Transactional(readOnly = true)
  public MobileBriefSignalPage getSignalSummaryPage(
      UUID projectId, UUID userId, String filterKey, String cursor, Integer limit) {
    // filter는 열린 어휘라 알려지지 않은 type도 거부하지 않고 그대로 넘긴다.
    List<String> types =
        filterKey == null || filterKey.isBlank() || SignalTypeLabel.ALL_KEY.equals(filterKey)
            ? null
            : List.of(filterKey);
    CursorPageParams params =
        CursorPageParams.resolve(cursor, limit, MobileBrief.SIGNAL_SUMMARY_PAGE_SIZE);
    BriefSignalCursor position =
        params.cursor() == null ? null : BriefSignalCursor.decode(params.cursor());
    LocalDate anchor = position == null ? BriefDay.today(mobileClock.clock()) : position.anchor();
    BriefDay.Range window = BriefDay.rangeOf(anchor);
    SignalSummaryPage page =
        signalListService.listByCreatedRange(
            projectId,
            userId,
            types,
            window.from(),
            window.toExclusive(),
            position == null ? null : position.signalCursor(),
            params.pageSize());
    return new MobileBriefSignalPage(toItems(page.items()), nextCursor(anchor, page));
  }

  private static String nextCursor(LocalDate anchor, SignalSummaryPage page) {
    return page.nextCursor() == null ? null : BriefSignalCursor.encode(anchor, page.nextCursor());
  }

  private static List<MobileBrief.FilterCount> toFilterCounts(Map<String, Long> countsByType) {
    MobileBrief.FilterCount all =
        new MobileBrief.FilterCount(
            SignalTypeLabel.ALL_KEY,
            SignalTypeLabel.ALL_LABEL,
            countsByType.values().stream().mapToLong(Long::longValue).sum());
    List<MobileBrief.FilterCount> typeChips =
        countsByType.entrySet().stream()
            .map(entry ->
                new MobileBrief.FilterCount(
                    entry.getKey(), SignalTypeLabel.of(entry.getKey()), entry.getValue()))
            .sorted(CHIP_ORDER)
            .toList();
    return Stream.concat(Stream.of(all), typeChips.stream()).toList();
  }

  private static List<MobileBrief.SignalItem> toItems(List<SignalSummary> summaries) {
    return summaries.stream()
        .map(summary -> new MobileBrief.SignalItem(summary.id(), summary.type(), summary.title()))
        .toList();
  }

  private static List<MobileBrief.Priority> toPriorities(List<BoardTask> tasks) {
    List<BoardTask> ordered =
        tasks.stream().sorted(PRIORITY_ORDER).limit(MobileBrief.PRIORITY_LIMIT).toList();
    return IntStream.range(0, ordered.size())
        .mapToObj(index ->
            new MobileBrief.Priority(
                index + 1, ordered.get(index).title(), ordered.get(index).id()))
        .toList();
  }
}
