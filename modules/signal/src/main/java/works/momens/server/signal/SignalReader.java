package works.momens.server.signal;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Signal 원본 조회를 위한 공개 API입니다. 소프트 삭제된 Signal은 조회 대상에서 제외합니다. */
public interface SignalReader {

  Optional<Snapshot> findLive(UUID signalId);

  /** 워크스페이스에 속한 삭제되지 않은 Signal 중 {@code signalIds}에 해당하는 것을 순서 없이 반환합니다. */
  List<Snapshot> findLiveByIds(UUID workspaceId, Collection<UUID> signalIds);

  /** 프로젝트 내에서 생성 시각이 {@code [from, toExclusive)} 범위에 속하는 삭제되지 않은 Signal을 생성 시각 내림차순으로 반환합니다. */
  List<Snapshot> findLiveByCreatedRange(UUID projectId, Instant from, Instant toExclusive);

  /**
   * task draft 생성과 시급도 평가의 입력으로 쓰는 의미 있는 근거를 {@code sort_order ASC, source_ref_id ASC}로 최대 10건
   * 반환한다. 근거가 없으면 빈 목록을 반환하고 source ref를 hydrate하지 않는다. 상세 조회와 달리 source 원문·URL·작성자는 포함하지 않는다.
   */
  List<DraftEvidence> findDraftEvidence(UUID signalId);

  /**
   * action 처리와 작업 응답의 출처 표시에 쓰는 Signal 스냅샷.
   *
   * <p>{@code type}·{@code description}·{@code impact}는 task draft 생성과 시급도 평가의 입력이다. evidence는 이 두
   * 경우에만 필요하므로 여기 포함하지 않고 {@link #findDraftEvidence(UUID)}로 분리한다.
   */
  record Snapshot(
      UUID id,
      UUID workspaceId,
      UUID projectId,
      String type,
      String title,
      String description,
      String impact,
      Instant createdAt) {}

  record DraftEvidence(String target, String change, String impact) {}
}
