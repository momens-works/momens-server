package works.momens.server.signal.action;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SignalActionRepository extends JpaRepository<SignalAction, UUID> {

  Optional<SignalAction> findBySignalId(UUID signalId);

  /** 처리 기록이 없으면 저장하고, 기존 기록이 review이면 다른 action으로 바꿉니다. 그 밖의 기록은 바꾸지 않고 0을 반환합니다. */
  @Modifying
  @Query(
      value =
          """
          INSERT INTO signal_actions
              (id, workspace_id, signal_id, action_type, result_task_id, processed_by_user_id)
          VALUES (:id, :workspaceId, :signalId, :actionType, :resultTaskId, :userId)
          ON CONFLICT (signal_id) DO UPDATE
             SET action_type = EXCLUDED.action_type,
                 result_task_id = EXCLUDED.result_task_id,
                 processed_by_user_id = EXCLUDED.processed_by_user_id,
                 processed_at = NOW(),
                 updated_at = NOW()
           WHERE signal_actions.action_type = 'review' AND EXCLUDED.action_type <> 'review'
          """,
      nativeQuery = true)
  int saveOrReplaceReview(
      @Param("id") UUID id,
      @Param("workspaceId") UUID workspaceId,
      @Param("signalId") UUID signalId,
      @Param("actionType") String actionType,
      @Param("resultTaskId") UUID resultTaskId,
      @Param("userId") UUID userId);
}
