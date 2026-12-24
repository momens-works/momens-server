package works.momens.server.project.core.internal;

import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.project.core.ProjectWriter;

@Service
@RequiredArgsConstructor
class ProjectWriterImpl implements ProjectWriter {

  private final ProjectRepository projectRepository;

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void markContextChanged(UUID projectId) {
    projectRepository.touchUpdatedAt(projectId, Instant.now());
  }
}
