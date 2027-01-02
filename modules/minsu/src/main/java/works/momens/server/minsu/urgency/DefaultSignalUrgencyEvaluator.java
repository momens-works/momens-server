package works.momens.server.minsu.urgency;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.minsu.SignalUrgencyEvaluator;
import works.momens.server.minsu.SignalUrgencyInput;
import works.momens.server.minsu.llm.MinsuJson;

@Component
@RequiredArgsConstructor
class DefaultSignalUrgencyEvaluator implements SignalUrgencyEvaluator {

  private final SignalUrgencyEvaluationRepository repository;
  private final MinsuSignalUrgencyProperties properties;
  private final MinsuJson json;

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void enroll(SignalUrgencyInput input) {
    if (!properties.enabled()) {
      return;
    }
    repository.insertIfAbsent(
        UUID.randomUUID(), input.workspaceId(), input.signalId(), json.write(input.signal()));
  }
}
