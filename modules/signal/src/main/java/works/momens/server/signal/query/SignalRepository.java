package works.momens.server.signal.query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SignalRepository extends JpaRepository<Signal, UUID> {

  // 시그널 본문에도 근거 내용이 들어가므로, worker가 만든 행은 근거가 하나 이상이고
  // 모두 현재 프로젝트에 공유되어 있어야 합니다. bool_and는 근거가 없으면 NULL입니다.
  String VISIBLE =
      """
       AND (s.metadata->>'producer' IS DISTINCT FROM 'momens-worker' OR (
         EXISTS (SELECT 1 FROM projects p
                 WHERE p.id = s.project_id AND p.workspace_id = s.workspace_id
                   AND p.status = 'active' AND p.deleted_at IS NULL)
         AND (SELECT bool_and(r.id IS NOT NULL)
              FROM signal_evidence e
              LEFT JOIN workspace_shared_source_refs r
                ON r.id = e.source_ref_id AND r.workspace_id = e.workspace_id
                  AND r.workspace_id = s.workspace_id AND r.signal_project_id = s.project_id::text
              WHERE e.signal_id = s.id)
       ))
      """;

  // action은 처리된 행도 읽어야 요청 재시도와 다른 action의 충돌을 구분할 수 있습니다.
  @Query(
      value = "SELECT s.* FROM signals s WHERE s.id = :id AND s.deleted_at IS NULL " + VISIBLE,
      nativeQuery = true)
  Optional<Signal> findByIdAndDeletedAtIsNull(@Param("id") UUID id);

  @Query(
      value =
          "SELECT s.* FROM signals s WHERE s.workspace_id = :workspaceId AND s.id IN (:ids) AND s.deleted_at IS NULL "
              + VISIBLE,
      nativeQuery = true)
  List<Signal> findByWorkspaceIdAndIdInAndDeletedAtIsNull(
      @Param("workspaceId") UUID workspaceId, @Param("ids") Collection<UUID> ids);

  // 상세 조회는 미처리(signal_actions에 행 없음) Signal만 대상으로 한다. 처리된 Signal을 다시 보는 inbox는
  // MVP 이후라, 소프트 삭제와 마찬가지로 처리된 Signal도 없는 것으로 취급한다.
  @Query(
      value =
          "SELECT s.* FROM signals s WHERE s.id = :id AND s.deleted_at IS NULL "
              + VISIBLE
              + " AND NOT EXISTS (SELECT 1 FROM signal_actions a WHERE a.signal_id = s.id)",
      nativeQuery = true)
  Optional<Signal> findUnprocessedById(@Param("id") UUID id);

  // 미처리 = signal_actions에 행이 없는 Signal(원장 존재 여부만 확인, MOM-65가 쓴다). 정렬은 생성
  // 시각 내림차순이고, worker가 evidence와 배치로 같이 insert해(D1) 동률이 날 수 있어 id 내림차순으로
  // 순서를 고정한다.
  @Query(
      value =
          "SELECT s.* FROM signals s WHERE s.project_id = :projectId AND s.deleted_at IS NULL "
              + VISIBLE
              + " AND NOT EXISTS (SELECT 1 FROM signal_actions a WHERE a.signal_id = s.id)"
              + " ORDER BY s.created_at DESC, s.id DESC",
      nativeQuery = true)
  List<Signal> findUnprocessedByProjectId(@Param("projectId") UUID projectId);

  // 브리프의 당일 시그널 집계 및 요약 문단의 입력 구성에 사용.
  // signal_actions와 무관하게 created_at이 [from, toExclusive) 범위인 Signal을
  // 조회한다(MOM-81). 전환이나 dismiss 여부와 상관없이 그날 온 시그널을 세고, 소프트 삭제는 제외한다.
  // 정렬과 id 보조 키는 미처리 조회와 같고, idx_signals_project_live 부분 인덱스를 탄다.
  @Query(
      value =
          "SELECT s.* FROM signals s WHERE s.project_id = :projectId AND s.deleted_at IS NULL "
              + VISIBLE
              + " AND s.created_at >= :from AND s.created_at < :toExclusive"
              + " ORDER BY s.created_at DESC, s.id DESC",
      nativeQuery = true)
  List<Signal> findByProjectIdAndCreatedRange(
      @Param("projectId") UUID projectId,
      @Param("from") Instant from,
      @Param("toExclusive") Instant toExclusive);
}
