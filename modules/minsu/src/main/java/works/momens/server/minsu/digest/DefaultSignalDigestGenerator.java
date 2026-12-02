package works.momens.server.minsu.digest;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.minsu.SignalDigestGenerator;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.minsu.llm.MinsuJson;

@Component
class DefaultSignalDigestGenerator implements SignalDigestGenerator {

  private final SignalDigestGenerationRepository repository;
  private final MinsuSignalDigestProperties properties;
  private final MinsuJson json;

  DefaultSignalDigestGenerator(
      SignalDigestGenerationRepository repository,
      MinsuSignalDigestProperties properties,
      MinsuJson json) {
    this.repository = repository;
    this.properties = properties;
    this.json = json;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void enroll(SignalDigestInput input) {
    if (!properties.enabled()) {
      return;
    }
    Instant enrolledAt = repository.currentDatabaseTime();
    if (SignalDigestGeneration.hasEnded(input.coveredTo(), enrolledAt)) {
      return;
    }
    String snapshot = json.write(input.signals());
    // 행이 존재하지 않으면 행 잠금만으로는 동시 접수를 제어할 수 없습니다. 따라서 동일한 요약 대상에 대한 행이 중복으로 생성되지 않도록 보장한 뒤, 행 잠금을 통해 입력
    // 갱신을 순차적으로 처리합니다.
    int inserted =
        repository.insertIfAbsent(
            UUID.randomUUID(),
            input.workspaceId(),
            input.projectId(),
            input.coveredFrom(),
            input.coveredTo(),
            snapshot,
            enrolledAt);
    if (inserted > 0) {
      return;
    }
    // 결과를 기록할 때와 동일한 행 잠금을 사용하여, 같은 행에 대한 생성 요청 접수와 결과 기록이 순차적으로 실행되도록 합니다.
    repository
        .lockByProjectIdAndCoveredRange(input.projectId(), input.coveredFrom(), input.coveredTo())
        .orElseThrow()
        .enroll(snapshot, enrolledAt, properties.execution().lastBackoff());
  }
}
