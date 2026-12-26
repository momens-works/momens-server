package works.momens.server.workspace.membership.internal;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface WorkspaceMemberRepository extends JpaRepository<WorkspaceMember, WorkspaceMemberId> {

  Optional<WorkspaceMember> findByWorkspaceIdAndUserId(UUID workspaceId, UUID userId);

  /**
   * MOM-0856에서 확정한 {@code created_at ASC, user_id ASC} 순서로 멤버십을 조회합니다.
   *
   * <p>사용자 식별자 비교를 SQL에서 처리하는 이유는 Java의 {@link java.util.UUID} 비교가 상위 64비트를 부호 있는 값으로 다뤄
   * PostgreSQL의 {@code uuid} 정렬과 다른 결과를 낼 수 있기 때문입니다. 멤버십 목록을 조회하는 두 public API가 해당 메서드를 함께 사용해 동일한
   * 정렬 기준을 유지합니다.
   */
  List<WorkspaceMember> findByWorkspaceIdOrderByCreatedAtAscUserIdAsc(UUID workspaceId);

  List<WorkspaceMember> findByUserId(UUID userId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  List<WorkspaceMember> findByUserIdOrderByWorkspaceIdAsc(UUID userId);

  /**
   * 사용자가 아직 워크스페이스 멤버가 아닌 경우에만 멤버십을 추가하고, 실제로 추가된 행 수를 반환합니다.
   *
   * <p>먼저 조회한 뒤 멤버십이 없으면 저장하는 방식은 같은 사용자에 대한 요청이 동시에 들어올 경우 두 요청이 모두 검증을 통과할 수 있습니다. 삽입을 단일 쿼리로
   * 처리하고 복합 기본 키가 중복 삽입을 방지하도록 합니다.
   */
  @Modifying(flushAutomatically = true)
  @Query(
      value =
          """
          INSERT INTO workspace_members (workspace_id, user_id, role, created_at, updated_at)
          VALUES (:workspaceId, :userId, :role, :now, :now)
          ON CONFLICT (workspace_id, user_id) DO NOTHING
          """,
      nativeQuery = true)
  int insertIfAbsent(
      @Param("workspaceId") UUID workspaceId,
      @Param("userId") UUID userId,
      @Param("role") String role,
      @Param("now") Instant now);

  /**
   * 현재 역할이 {@code currentRole}일 때만 {@code newRole}로 변경하고 변경된 행 수를 반환합니다.
   *
   * <p>조건과 변경을 한 쿼리로 처리해, 동시에 들어온 소유권 이전 중 하나만 owner 행을 변경하게 합니다.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          UPDATE workspace_members SET role = :newRole, updated_at = :now
          WHERE workspace_id = :workspaceId AND user_id = :userId AND role = :currentRole
          """,
      nativeQuery = true)
  int replaceRole(
      @Param("workspaceId") UUID workspaceId,
      @Param("userId") UUID userId,
      @Param("currentRole") String currentRole,
      @Param("newRole") String newRole,
      @Param("now") Instant now);

  @Query(
      value =
          """
          SELECT user_id FROM workspace_members
          WHERE workspace_id = :workspaceId AND user_id = :userId AND role = 'owner'
          FOR UPDATE
          """,
      nativeQuery = true)
  Optional<UUID> lockOwner(@Param("workspaceId") UUID workspaceId, @Param("userId") UUID userId);

  /**
   * owner가 아닌 멤버의 역할을 변경하고 대상 행 수를 반환합니다. 역할이 그대로이면 {@code updated_at}을 유지합니다.
   *
   * <p>먼저 조회한 뒤 변경하면 그 사이 소유권을 이전받은 멤버를 강등할 수 있으므로 owner 여부를 쿼리에서 확인합니다.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          UPDATE workspace_members
          SET role = :role, updated_at = CASE WHEN role = :role THEN updated_at ELSE :now END
          WHERE workspace_id = :workspaceId AND user_id = :userId AND role <> 'owner'
          """,
      nativeQuery = true)
  int changeRoleUnlessOwner(
      @Param("workspaceId") UUID workspaceId,
      @Param("userId") UUID userId,
      @Param("role") String role,
      @Param("now") Instant now);

  /** owner가 아닌 멤버를 삭제하고 삭제된 행 수를 반환합니다. owner 여부를 쿼리에서 확인하는 이유는 역할 변경과 같습니다. */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          DELETE FROM workspace_members
          WHERE workspace_id = :workspaceId AND user_id = :userId AND role <> 'owner'
          """,
      nativeQuery = true)
  int deleteUnlessOwner(@Param("workspaceId") UUID workspaceId, @Param("userId") UUID userId);

  @Query(
      """
      select m from WorkspaceMember m where m.workspaceId = :workspaceId
        and (:afterId is null or m.createdAt > :after or (m.createdAt = :after and m.userId > :afterId))
      order by m.createdAt asc, m.userId asc
      """)
  List<WorkspaceMember> findPage(UUID workspaceId, Instant after, UUID afterId, Pageable pageable);
}
