package works.momens.server.project.task.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface ProjectTaskStateRepository extends JpaRepository<ProjectTaskState, UUID> {
  List<ProjectTaskState> findByProjectIdOrderByPositionAscIdAsc(UUID projectId);

  @Query(value = "select id from projects where id=:projectId for update", nativeQuery = true)
  UUID lockProject(UUID projectId);

  @Query(value = "select id from projects where id=:projectId for share", nativeQuery = true)
  UUID lockWorkflowForUse(UUID projectId);
}
