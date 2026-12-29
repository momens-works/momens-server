package works.momens.server.workspace.core.internal;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface WorkspaceRepository extends JpaRepository<Workspace, UUID> {

  Optional<Workspace> findBySlug(String slug);

  boolean existsBySlug(String slug);

  /** 행을 잠가 외래 키로 참조하는 멤버십이 새로 추가되지 못하게 합니다. */
  @Query(
      value = "SELECT id FROM workspaces WHERE id IN (:ids) ORDER BY id FOR UPDATE",
      nativeQuery = true)
  List<UUID> lockAll(@Param("ids") Collection<UUID> ids);

  /**
   * 전달받은 ID에 해당하는 워크스페이스를 조회합니다.
   *
   * <p>사용자가 어느 워크스페이스에 속하는지는 {@code membership} 하위 도메인이 관리하므로 이 조회에서는 {@code workspace_members}를
   * 참조하지 않습니다. 호출하는 쪽에서 멤버십 공개 계약을 통해 워크스페이스 ID를 확정한 뒤 전달합니다.
   */
  List<Workspace> findByIdInOrderByCreatedAtDesc(Collection<UUID> workspaceIds);
}
