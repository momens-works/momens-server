package works.momens.server.minsu.urgency;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SignalUrgencyEvaluationRepository extends JpaRepository<SignalUrgencyEvaluation, UUID> {

  @Query(value = "SELECT NOW()", nativeQuery = true)
  Instant currentDatabaseTime();

  @Modifying
  @Query(
      value =
          """
          INSERT INTO minsu_signal_urgency_evaluations (
              id, workspace_id, signal_id, input_snapshot, status, next_attempt_at)
          VALUES (:id, :workspaceId, :signalId, CAST(:inputSnapshot AS jsonb), 'pending', NOW())
          ON CONFLICT (signal_id) DO NOTHING
          """,
      nativeQuery = true)
  void insertIfAbsent(
      @Param("id") UUID id,
      @Param("workspaceId") UUID workspaceId,
      @Param("signalId") UUID signalId,
      @Param("inputSnapshot") String inputSnapshot);

  List<SignalUrgencyEvaluation> findByWorkspaceIdAndSignalIdInAndUrgencyIsNotNull(
      UUID workspaceId, Collection<UUID> signalIds);

  @Query(
      value =
          "SELECT * FROM minsu_signal_urgency_evaluations "
              + "WHERE status = 'processing' AND lease_expires_at <= NOW() "
              + "ORDER BY lease_expires_at ASC LIMIT :limit FOR UPDATE SKIP LOCKED",
      nativeQuery = true)
  List<SignalUrgencyEvaluation> lockExpiredProcessing(@Param("limit") int limit);

  @Query(
      value =
          "SELECT * FROM minsu_signal_urgency_evaluations "
              + "WHERE status = 'pending' AND next_attempt_at <= NOW() "
              + "ORDER BY next_attempt_at ASC LIMIT :limit FOR UPDATE SKIP LOCKED",
      nativeQuery = true)
  List<SignalUrgencyEvaluation> lockDuePending(@Param("limit") int limit);

  @Query(
      value = "SELECT * FROM minsu_signal_urgency_evaluations WHERE id = :id FOR UPDATE",
      nativeQuery = true)
  Optional<SignalUrgencyEvaluation> lockById(@Param("id") UUID id);
}
