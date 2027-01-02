package works.momens.server.signal.query;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.FieldValidationException;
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
import works.momens.server.workspace.membership.WorkspaceMembershipReader;

/**
 * Signal 목록 조회 서비스. 프로젝트가 속한 workspace를 해석하고 요청자의 멤버십을 검사한 뒤 Signal을 반환한다. 시그널 탭은 처리 상태별 Signal을
 * 조회하고, 브리프는 당일 생성 범위의 Signal을 조회한다.
 *
 * <p>Signal 처리 여부는 사용자별이 아니라 프로젝트 단위로 관리하므로 요청자의 역할만 한 번 조회하면 충분합니다. 프로젝트 멤버 목록 조회와 달리 멤버 목록을 응답에
 * 함께 포함하지 않습니다.
 *
 * <p>커서 페이지 조회는 전량 조회 뒤 메모리에서 자른다. 프로젝트당 시그널 규모가 크지 않아 지금은 이 방식으로 충분하고, AIP-158도 초기 규모가 작은 컬렉션에는 전량
 * 조회 뒤 자르는 구현을 인정한다. 목록이 커지면 응답 형식은 그대로 두고 조회 쿼리만 keyset 방식으로 바꾼다. 커서는 마지막으로 본 항목의 생성 시각과 id를
 * base64로 감싼 문자열이고, 정렬 동률을 id로 고정하므로 페이지 사이에 Signal이 바뀌어도 다음 페이지의 위치가 밀리지 않는다.
 */
@Service
@RequiredArgsConstructor
class SignalListServiceImpl implements SignalListService {

  private final SignalRepository signalRepository;
  private final ProjectReader projectReader;
  private final WorkspaceMembershipReader workspaceMembershipReader;
  private final SignalEvidenceRepository signalEvidenceRepository;
  private final SourceRefReader sourceRefReader;
  private final SignalUrgencyReader signalUrgencyReader;

  @Override
  @Transactional(readOnly = true)
  public SignalListPage listByStatus(
      UUID projectId,
      UUID userId,
      SignalListStatus status,
      SignalType type,
      SignalSort sort,
      String cursor,
      int limit) {
    UUID workspaceId = requireMember(projectId, userId);
    int pageSize = resolvePageSize(limit);
    Cursor position = Cursor.decode(cursor, sort);
    List<Signal> base =
        switch (status) {
          case UNPROCESSED -> signalRepository.findUnprocessedByProjectId(projectId);
          case REVIEWED -> signalRepository.findReviewedByProjectId(projectId);
        };
    Slice slice =
        slice(
            base,
            type == null ? null : List.of(type.value()),
            sort,
            sort == SignalSort.URGENCY ? findUrgencies(workspaceId, base) : Map.of(),
            position,
            pageSize);
    return new SignalListPage(
        toItems(workspaceId, slice.signals()),
        slice.nextCursor(),
        signalRepository.countUnprocessedByProjectId(projectId),
        signalRepository.countReviewedByProjectId(projectId));
  }

  @Override
  @Transactional(readOnly = true)
  public SignalSummaryPage listByCreatedRange(
      UUID projectId,
      UUID userId,
      Collection<String> types,
      Instant createdFrom,
      Instant createdToExclusive,
      String cursor,
      int limit) {
    requireMember(projectId, userId);
    // 잘못된 limit이나 커서는 조회 전에 거른다(불필요한 DB 조회 방지).
    int pageSize = resolvePageSize(limit);
    Cursor position = Cursor.decode(cursor, SignalSort.LATEST);
    List<Signal> base =
        signalRepository.findByProjectIdAndCreatedRange(projectId, createdFrom, createdToExclusive);
    Slice slice = slice(base, types, SignalSort.LATEST, Map.of(), position, pageSize);
    return new SignalSummaryPage(
        slice.signals().stream().map(SignalListServiceImpl::toSummary).toList(),
        slice.nextCursor());
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Long> countByCreatedRange(
      UUID projectId, UUID userId, Instant createdFrom, Instant createdToExclusive) {
    requireMember(projectId, userId);
    return signalRepository
        .findByProjectIdAndCreatedRange(projectId, createdFrom, createdToExclusive)
        .stream()
        .collect(Collectors.groupingBy(Signal::getType, Collectors.counting()));
  }

  private static int resolvePageSize(int limit) {
    if (limit < 1) {
      throw new BusinessException(
          CommonErrorCode.COMMON_VALIDATION_FAILED, Map.of("limit", String.valueOf(limit)));
    }
    return Math.min(limit, MAX_PAGE_SIZE);
  }

  private Map<UUID, SignalUrgency> findUrgencies(UUID workspaceId, List<Signal> signals) {
    return signalUrgencyReader.findBySignalIds(
        workspaceId, signals.stream().map(Signal::getId).toList());
  }

  private static Slice slice(
      List<Signal> base,
      Collection<String> types,
      SignalSort sort,
      Map<UUID, SignalUrgency> urgencies,
      Cursor position,
      int pageSize) {
    boolean allTypes = types == null || types.isEmpty();
    Comparator<Cursor> order = Cursor.order(sort);
    Function<Signal, Cursor> positionOf = signal -> Cursor.of(signal, sort, urgencies);
    List<Signal> filtered =
        base.stream()
            .filter(signal -> allTypes || types.contains(signal.getType()))
            .filter(
                signal -> position == null || order.compare(positionOf.apply(signal), position) > 0)
            .sorted(Comparator.comparing(positionOf, order))
            .toList();
    List<Signal> paged = filtered.subList(0, Math.min(pageSize, filtered.size()));
    String nextCursor =
        filtered.size() > paged.size() ? positionOf.apply(paged.getLast()).encode() : null;
    return new Slice(paged, nextCursor);
  }

  private List<SignalListPage.Item> toItems(UUID workspaceId, List<Signal> signals) {
    if (signals.isEmpty()) {
      return List.of();
    }
    List<SignalEvidence> links =
        signalEvidenceRepository.findBySignalIdInOrderBySortOrderAscSourceRefIdAsc(
            signals.stream().map(Signal::getId).toList());
    Map<UUID, String> sourceTypes =
        sourceRefReader
            .findByIds(
                workspaceId, links.stream().map(SignalEvidence::getSourceRefId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(SourceRefView::id, SourceRefView::sourceType));
    // 상세 조회와 같이 원본이 없는 근거는 제외한다.
    Map<UUID, List<String>> sourcesBySignal =
        links.stream()
            .filter(link -> sourceTypes.containsKey(link.getSourceRefId()))
            .collect(
                Collectors.groupingBy(
                    SignalEvidence::getSignalId,
                    Collectors.mapping(
                        link -> sourceTypes.get(link.getSourceRefId()), Collectors.toList())));
    return signals.stream()
        .map(signal -> {
          List<String> sources = sourcesBySignal.getOrDefault(signal.getId(), List.of());
          return new SignalListPage.Item(
              toSummary(signal),
              signal.getCreatedAt(),
              sources.stream().distinct().toList(),
              sources.size());
        })
        .toList();
  }

  private UUID requireMember(UUID projectId, UUID userId) {
    UUID workspaceId =
        projectReader
            .workspaceIdOf(projectId)
            .orElseThrow(() ->
                new BusinessException(
                    ProjectErrorCode.PROJECT_NOT_FOUND,
                    Map.of("project_id", projectId.toString())));
    if (workspaceMembershipReader.roleOf(workspaceId, userId).isEmpty()) {
      throw new BusinessException(
          CommonErrorCode.AUTH_FORBIDDEN, Map.of("project_id", projectId.toString()));
    }
    return workspaceId;
  }

  private static SignalSummary toSummary(Signal signal) {
    return new SignalSummary(
        signal.getId(),
        signal.getType(),
        signal.getTitle(),
        signal.getImpact(),
        signal.getMinsuSuggestion());
  }

  private record Slice(List<Signal> signals, String nextCursor) {}

  /**
   * 정렬에서 항목의 위치를 나타내는 커서. 마지막으로 본 항목보다 뒤에 오는 행만 다음 페이지에 담는다.
   *
   * <p>id 비교는 canonical hex 문자열로 한다. PostgreSQL의 uuid 정렬은 바이트(부호 없음) 순서라 Java {@link
   * UUID#compareTo(UUID)}의 부호 있는 비교와 다르고, hex 문자열 사전순이 바이트 순서와 일치한다.
   *
   * @param urgency 시급도순 커서만 값을 갖고, 나머지는 null이다. 평가된 시급도가 없으면 MEDIUM으로 본다. 페이지를 넘기는 동안 평가가 끝난
   *     Signal은 순서가 바뀌어 다음 페이지에서 빠지거나 다시 나올 수 있다.
   */
  private record Cursor(SignalUrgency urgency, Instant createdAt, UUID id) {

    private static final Comparator<Cursor> OLDEST =
        Comparator.comparing(Cursor::createdAt).thenComparing(cursor -> cursor.id().toString());

    static Comparator<Cursor> order(SignalSort sort) {
      return switch (sort) {
        case LATEST -> OLDEST.reversed();
        case OLDEST -> OLDEST;
        case URGENCY -> Comparator.comparing(Cursor::urgency).thenComparing(OLDEST.reversed());
      };
    }

    static Cursor of(Signal signal, SignalSort sort, Map<UUID, SignalUrgency> urgencies) {
      SignalUrgency urgency =
          sort == SignalSort.URGENCY
              ? urgencies.getOrDefault(signal.getId(), SignalUrgency.MEDIUM)
              : null;
      return new Cursor(urgency, signal.getCreatedAt(), signal.getId());
    }

    static Cursor decode(String cursor, SignalSort sort) {
      if (cursor == null) {
        return null;
      }
      try {
        String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        String[] parts = raw.split("\\|");
        boolean byUrgency = sort == SignalSort.URGENCY;
        if (parts.length != (byUrgency ? 3 : 2)) {
          throw new IllegalArgumentException("커서 구성 요소의 수가 정렬 기준과 맞지 않는다");
        }
        return new Cursor(
            byUrgency ? SignalUrgency.valueOf(parts[2]) : null,
            Instant.parse(parts[0]),
            UUID.fromString(parts[1]));
      } catch (RuntimeException e) {
        throw FieldValidationException.forField("cursor");
      }
    }

    String encode() {
      String raw = createdAt + "|" + id + (urgency == null ? "" : "|" + urgency);
      return Base64.getUrlEncoder()
          .withoutPadding()
          .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
  }
}
