package works.momens.server.signal.action;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SignalActionRepository extends JpaRepository<SignalAction, UUID> {

  Optional<SignalAction> findBySignalId(UUID signalId);

  /** review로 처리된 기록만 바꿉니다. 동시에 다른 action으로 바뀌었거나 기록이 없으면 0을 반환합니다. */
  @Modifying
  @Query(
      """
      UPDATE SignalAction action
         SET action.actionType = :actionType,
             action.resultTaskId = :resultTaskId,
             action.processedByUserId = :userId,
             action.processedAt = :processedAt,
             action.updatedAt = :processedAt
       WHERE action.signalId = :signalId
         AND action.actionType = 'review'
      """)
  int replaceReview(
      @Param("signalId") UUID signalId,
      @Param("actionType") String actionType,
      @Param("resultTaskId") UUID resultTaskId,
      @Param("userId") UUID userId,
      @Param("processedAt") Instant processedAt);
}
