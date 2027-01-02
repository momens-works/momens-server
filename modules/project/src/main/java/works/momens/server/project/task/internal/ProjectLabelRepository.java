package works.momens.server.project.task.internal;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ProjectLabelRepository extends JpaRepository<ProjectLabel, UUID> {
  List<ProjectLabel> findByProjectIdOrderByNameAsc(UUID projectId);

  long countByProjectIdAndIdIn(UUID projectId, Collection<UUID> ids);
}
