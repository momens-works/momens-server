package works.momens.server.project.core.internal;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ProjectRepository extends JpaRepository<Project, UUID> {

  Optional<Project> findByIdAndDeletedAtIsNull(UUID id);

  /** 소프트 삭제되지 않은 프로젝트의 {@code updated_at}만 갱신합니다. JPQL bulk update라 다른 컬럼은 바뀌지 않습니다. */
  @Modifying(flushAutomatically = true)
  @Query("update Project p set p.updatedAt = :now where p.id = :id and p.deletedAt is null")
  void touchUpdatedAt(UUID id, Instant now);

  @Lock(LockModeType.PESSIMISTIC_READ)
  @Query("select p from Project p where p.id = :id and p.deletedAt is null")
  Optional<Project> findActiveWithLock(@Param("id") UUID id);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from Project p where p.id = :id and p.deletedAt is null")
  Optional<Project> findActiveForUpdate(@Param("id") UUID id);

  List<Project> findByWorkspaceIdInAndDeletedAtIsNullOrderByCreatedAtDesc(
      Collection<UUID> workspaceIds);

  /** 소유자는 별도 배치 조회로 조합해 행별 추가 조회를 피합니다. */
  @Query(
      """
      select new works.momens.server.project.core.internal.ProjectDetailRow(
          p.id, p.workspaceId, p.label, p.name, p.description, p.status, p.ownerId,
          p.targetDate, p.healthStatus, p.summary, p.unresolvedCount, p.vocSignalCount,
          p.lastContextAt, p.metadata, p.createdAt, p.updatedAt)
      from Project p
      where p.workspaceId = :workspaceId and p.deletedAt is null
      order by p.createdAt desc
      """)
  List<ProjectDetailRow> findDetailRowsByWorkspaceId(@Param("workspaceId") UUID workspaceId);

  @Query(
      """
      select new works.momens.server.project.core.internal.ProjectDetailRow(
          p.id, p.workspaceId, p.label, p.name, p.description, p.status, p.ownerId,
          p.targetDate, p.healthStatus, p.summary, p.unresolvedCount, p.vocSignalCount,
          p.lastContextAt, p.metadata, p.createdAt, p.updatedAt)
      from Project p
      where p.workspaceId = :workspaceId and p.deletedAt is null
      and (:beforeId is null or p.createdAt < :before or (p.createdAt = :before and p.id < :beforeId))
      order by p.createdAt desc, p.id desc
      """)
  List<ProjectDetailRow> findPage(
      UUID workspaceId, Instant before, UUID beforeId, Pageable pageable);

  @Query(
      """
      select new works.momens.server.project.core.internal.ProjectDetailRow(
          p.id, p.workspaceId, p.label, p.name, p.description, p.status, p.ownerId,
          p.targetDate, p.healthStatus, p.summary, p.unresolvedCount, p.vocSignalCount,
          p.lastContextAt, p.metadata, p.createdAt, p.updatedAt)
      from Project p
      where p.workspaceId = :workspaceId and p.deletedAt is null
      and p.id in :ids
      order by p.createdAt desc
      """)
  List<ProjectDetailRow> findRowsByIds(UUID workspaceId, Collection<UUID> ids);

  @Query(
      """
      select new works.momens.server.project.core.internal.ProjectReferenceRow(
          p.id, p.label, p.name)
      from Project p
      where p.workspaceId = :workspaceId and p.deletedAt is null
      and (:afterId is null or p.id > :afterId)
      order by p.id asc
      """)
  List<ProjectReferenceRow> findReferencePage(UUID workspaceId, UUID afterId, Pageable pageable);
}
