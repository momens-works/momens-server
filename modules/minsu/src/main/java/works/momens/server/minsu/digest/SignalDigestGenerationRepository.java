package works.momens.server.minsu.digest;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SignalDigestGenerationRepository extends JpaRepository<SignalDigestGeneration, UUID> {

  String LOCK_EXPIRED_PROCESSING_SQL =
      "SELECT * FROM minsu_signal_digest_generations "
          + "WHERE status = 'processing' AND lease_expires_at <= NOW() "
          + "ORDER BY lease_expires_at ASC LIMIT :limit FOR UPDATE SKIP LOCKED";

  String LOCK_DUE_PENDING_SQL =
      "SELECT * FROM minsu_signal_digest_generations "
          + "WHERE status = 'pending' AND next_attempt_at <= NOW() "
          + "ORDER BY next_attempt_at ASC LIMIT :limit FOR UPDATE SKIP LOCKED";

  @Query(value = "SELECT NOW()", nativeQuery = true)
  Instant currentDatabaseTime();

  @Modifying
  @Query(
      value =
          """
          INSERT INTO minsu_signal_digest_generations (
              id, workspace_id, project_id, covered_from, covered_to, input_snapshot,
              status, input_version, next_attempt_at)
          VALUES (
              :id, :workspaceId, :projectId, :coveredFrom, :coveredTo, CAST(:inputSnapshot AS jsonb),
              'pending', 1, :enrolledAt)
          ON CONFLICT (project_id, covered_from, covered_to) DO NOTHING
          """,
      nativeQuery = true)
  int insertIfAbsent(
      @Param("id") UUID id,
      @Param("workspaceId") UUID workspaceId,
      @Param("projectId") UUID projectId,
      @Param("coveredFrom") Instant coveredFrom,
      @Param("coveredTo") Instant coveredTo,
      @Param("inputSnapshot") String inputSnapshot,
      @Param("enrolledAt") Instant enrolledAt);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      """
      select d from SignalDigestGeneration d
      where d.projectId = :projectId
        and d.coveredFrom = :coveredFrom
        and d.coveredTo = :coveredTo
      """)
  Optional<SignalDigestGeneration> lockByProjectIdAndCoveredRange(
      @Param("projectId") UUID projectId,
      @Param("coveredFrom") Instant coveredFrom,
      @Param("coveredTo") Instant coveredTo);

  @Query(
      """
      select d.summary from SignalDigestGeneration d
      where d.workspaceId = :workspaceId
        and d.projectId = :projectId
        and d.coveredFrom = :coveredFrom
        and d.coveredTo = :coveredTo
      """)
  Optional<String> findSummary(
      @Param("workspaceId") UUID workspaceId,
      @Param("projectId") UUID projectId,
      @Param("coveredFrom") Instant coveredFrom,
      @Param("coveredTo") Instant coveredTo);

  @Query(value = LOCK_EXPIRED_PROCESSING_SQL, nativeQuery = true)
  List<SignalDigestGeneration> lockExpiredProcessing(@Param("limit") int limit);

  @Query(value = LOCK_DUE_PENDING_SQL, nativeQuery = true)
  List<SignalDigestGeneration> lockDuePending(@Param("limit") int limit);

  @Query(
      value = "SELECT * FROM minsu_signal_digest_generations WHERE id = :id FOR UPDATE",
      nativeQuery = true)
  Optional<SignalDigestGeneration> lockById(@Param("id") UUID id);
}
