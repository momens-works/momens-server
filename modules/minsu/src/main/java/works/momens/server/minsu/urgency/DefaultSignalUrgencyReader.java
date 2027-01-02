package works.momens.server.minsu.urgency;

import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.minsu.SignalUrgency;
import works.momens.server.minsu.SignalUrgencyReader;

@Component
@RequiredArgsConstructor
class DefaultSignalUrgencyReader implements SignalUrgencyReader {

  private static final Map<String, SignalUrgency> BY_VALUE =
      Arrays.stream(SignalUrgency.values())
          .collect(Collectors.toMap(SignalUrgency::value, Function.identity()));

  private final SignalUrgencyEvaluationRepository repository;

  @Override
  @Transactional(readOnly = true)
  public Map<UUID, SignalUrgency> findBySignalIds(UUID workspaceId, Collection<UUID> signalIds) {
    if (signalIds.isEmpty()) {
      return Map.of();
    }
    return repository
        .findByWorkspaceIdAndSignalIdInAndUrgencyIsNotNull(workspaceId, signalIds)
        .stream()
        .collect(
            Collectors.toMap(
                SignalUrgencyEvaluationRepository.EvaluatedUrgency::signalId,
                evaluation -> BY_VALUE.get(evaluation.urgency())));
  }
}
