package works.momens.server.project.task.internal;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import works.momens.server.project.task.TaskScope;

interface TaskRepository extends JpaRepository<Task, UUID> {
  List<Task> findByProjectIdAndMilestoneIdAndDeletedAtIsNull(UUID projectId, UUID milestoneId);

  @EntityGraph(attributePaths = "roles")
  List<Task> findByWorkspaceIdAndProjectIdAndIdInAndDeletedAtIsNull(
      UUID workspaceId, UUID projectId, Collection<UUID> ids);

  List<Task> findByStateIdAndDeletedAtIsNull(UUID stateId);

  List<Task> findByProjectIdAndLabelIdsContainingAndDeletedAtIsNull(UUID projectId, UUID labelId);

  /**
   * 사용자를 본문에서 멘션한 태스크를 최근 멘션 순으로 조회합니다. 삭제된 태스크는 제외합니다. {@code (mentioned_user_id, created_at)}
   * 인덱스를 사용할 수 있는지 통합 테스트가 이 SQL로 확인합니다.
   */
  String ACTIVE_BY_MENTIONED_USER_SQL =
      """
      select m.task_id
      from task_mentions m
      join tasks t on t.id = m.task_id
      where m.mentioned_user_id = :userId
        and t.deleted_at is null
      order by m.created_at desc
      limit :limit
      """;

  /** 값이 바뀌지 않는 수정 요청도 커밋 시 읽은 버전을 검사합니다. */
  @Lock(LockModeType.OPTIMISTIC)
  @Query("select e from Task e where e.id = :id and e.deletedAt is null")
  Optional<Task> findForMutation(UUID id);

  /** 소프트 삭제되지 않은 태스크의 {@code updated_at}만 갱신합니다. JPQL bulk update라 {@code version}은 오르지 않습니다. */
  @Modifying(flushAutomatically = true)
  @Query("update Task t set t.updatedAt = :now where t.id = :id and t.deletedAt is null")
  void touchUpdatedAt(UUID id, Instant now);

  /** 상세용 단건 조회. 소프트 삭제된 태스크는 제외합니다. */
  Optional<Task> findByIdAndDeletedAtIsNull(UUID taskId);

  Optional<Task> findByWorkspaceIdAndIdAndDeletedAtIsNull(UUID workspaceId, UUID taskId);

  Optional<Task> findByWorkspaceIdAndLabelAndDeletedAtIsNull(UUID workspaceId, String label);

  /**
   * draft 반영용 단건 조회. 조회한 행을 잠가 조건 검사와 갱신 사이에 다른 트랜잭션의 수정이 끼어들지 않게 합니다.
   *
   * <p>소프트 삭제된 태스크를 제외하므로 결과가 비었다는 것이 곧 반영할 대상이 없다는 뜻입니다.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from Task t where t.id = :taskId and t.deletedAt is null")
  Optional<Task> lockByIdAndDeletedAtIsNull(UUID taskId);

  /** 소속 확인용 projection 조회. 태스크 본문을 읽지 않고 workspace와 project만 가져옵니다. */
  @Query(
      """
      select new works.momens.server.project.task.TaskScope(t.workspaceId, t.projectId)
      from Task t
      where t.id = :taskId and t.deletedAt is null
      """)
  Optional<TaskScope> findScopeById(UUID taskId);

  /** 태스크의 소속 확인을 위한 projection 조회입니다. {@link #findScopeById}와 달리 소프트 삭제된 태스크도 조회합니다. */
  @Query(
      """
      select new works.momens.server.project.task.TaskScope(t.workspaceId, t.projectId)
      from Task t
      where t.id = :taskId
      """)
  Optional<TaskScope> findScopeIncludingDeletedById(UUID taskId);

  /** 이벤트 발행용 projection 조회입니다. 사용자가 담당한 태스크를 모든 워크스페이스에서 찾고, 소프트 삭제된 태스크는 제외합니다. */
  @Query(
      """
      select new works.momens.server.project.task.internal.TaskEventTarget(t.workspaceId, t.id)
      from Task t
      where t.assigneeId = :assigneeId and t.deletedAt is null
      """)
  List<TaskEventTarget> findEventTargetsByAssigneeId(UUID assigneeId);

  /**
   * 보드용 조회. 주어진 상태의 소프트 삭제되지 않은 태스크를 생성 시각 내림차순으로, 같은 시각은 id 내림차순으로 정렬합니다. id 보조 정렬은 같은 마이크로초 생성 행의
   * 순서를 고정하기 위한 것입니다(pagination-tiebreaker 규칙).
   */
  @EntityGraph(attributePaths = "roles")
  List<Task> findByProjectIdAndStatusInAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(
      UUID projectId, Collection<String> statuses);

  @EntityGraph(attributePaths = "roles")
  List<Task> findByProjectIdAndDeletedAtIsNullOrderByCreatedAtDesc(UUID projectId);

  @EntityGraph(attributePaths = {"roles", "labelIds"})
  List<Task> findByWorkspaceIdAndDeletedAtIsNullOrderByCreatedAtDesc(UUID workspaceId);

  /**
   * 진행률 계산용 조회. 주어진 상태의 소프트 삭제되지 않은 태스크 수를 상태별로 조회합니다.
   *
   * <p>보드 조회와 동일한 조건(projectId, status, 소프트 삭제 제외)을 사용합니다. 전체 태스크 수와 done 태스크 수를 같은 조회 결과를 기준으로 계산해
   * 목록과 진행률이 항상 같은 기준을 사용하도록 합니다. 진행률 계산에는 개수만 필요하므로 본문과 정렬은 조회하지 않습니다.
   */
  @Query(
      """
      select new works.momens.server.project.task.internal.StatusCount(t.status, count(t))
      from Task t
      where t.projectId = :projectId
        and t.status in :statuses
        and t.deletedAt is null
      group by t.status
      """)
  List<StatusCount> countByStatus(UUID projectId, Collection<String> statuses);

  @Query(
      """
      select t from Task t
      where t.workspaceId = :workspaceId and t.deletedAt is null
        and (:projectId is null or t.projectId = :projectId)
        and (:assigneeId is null or t.assigneeId = :assigneeId)
        and (:unassignedOnly = false or t.assigneeId is null)
        and (:status is null or t.status = :status)
        and (:beforeId is null or t.createdAt < :before or (t.createdAt = :before and t.id < :beforeId))
      order by t.createdAt desc, t.id desc
      """)
  List<Task> findPage(
      UUID workspaceId,
      UUID projectId,
      UUID assigneeId,
      boolean unassignedOnly,
      String status,
      Instant before,
      UUID beforeId,
      Pageable pageable);

  @Query(value = ACTIVE_BY_MENTIONED_USER_SQL, nativeQuery = true)
  List<UUID> findActiveTaskIdsByMentionedUser(UUID userId, int limit);
}
