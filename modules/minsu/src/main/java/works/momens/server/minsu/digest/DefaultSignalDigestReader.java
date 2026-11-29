package works.momens.server.minsu.digest;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.minsu.SignalDigestReader;

@Component
class DefaultSignalDigestReader implements SignalDigestReader {

  private final SignalDigestGenerationRepository repository;

  DefaultSignalDigestReader(SignalDigestGenerationRepository repository) {
    this.repository = repository;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<String> findByCoveredRange(
      UUID workspaceId, UUID projectId, Instant coveredFrom, Instant coveredTo) {
    return repository.findSummary(workspaceId, projectId, coveredFrom, coveredTo);
  }
}
