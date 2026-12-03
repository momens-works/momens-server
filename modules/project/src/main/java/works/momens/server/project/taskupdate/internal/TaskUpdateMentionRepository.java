package works.momens.server.project.taskupdate.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface TaskUpdateMentionRepository
    extends JpaRepository<TaskUpdateMention, TaskUpdateMentionId> {

  /**
   * 사용자를 멘션한 댓글을 최근 멘션 순으로 조회합니다. 삭제된 댓글과 삭제된 태스크의 댓글은 제외합니다. {@code (mentioned_user_id,
   * created_at)} 인덱스를 사용할 수 있는지 통합 테스트가 이 SQL로 확인합니다.
   */
  String ACTIVE_BY_MENTIONED_USER_SQL =
      """
      select m.task_update_id
      from task_update_mentions m
      join task_updates u on u.id = m.task_update_id
      join tasks t on t.id = u.task_id
      where m.mentioned_user_id = :userId
        and u.deleted_at is null
        and t.deleted_at is null
      order by m.created_at desc
      limit :limit
      """;

  @Query(value = ACTIVE_BY_MENTIONED_USER_SQL, nativeQuery = true)
  List<UUID> findActiveTaskUpdateIdsByMentionedUser(UUID userId, int limit);
}
