package works.momens.server.minsu.urgency;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.minsu.llm.LlmExecutionProperties;

@Slf4j
@Component
@RequiredArgsConstructor
class SignalUrgencyEvaluationLedger {

  private final SignalUrgencyEvaluationRepository repository;
  private final MinsuSignalUrgencyProperties properties;

  @Transactional
  List<Claim> claimDue(int limit) {
    List<SignalUrgencyEvaluation> due = new ArrayList<>(repository.lockExpiredProcessing(limit));
    if (due.size() < limit) {
      due.addAll(repository.lockDuePending(limit - due.size()));
    }
    Instant leaseExpiresAt = repository.currentDatabaseTime().plus(properties.execution().lease());
    List<Claim> claims = new ArrayList<>();
    for (SignalUrgencyEvaluation evaluation : due) {
      // 마지막 시도의 결과를 기록하기 전에 프로세스가 종료된 행입니다. 다시 claim하면 최대 시도 횟수를 넘습니다.
      if (evaluation.isExhausted(properties.execution().maxAttempts())) {
        fail(evaluation);
        continue;
      }
      UUID claimToken = UUID.randomUUID();
      evaluation.claim(claimToken, leaseExpiresAt);
      claims.add(new Claim(evaluation.getId(), claimToken, evaluation.getInputSnapshot()));
    }
    return claims;
  }

  /** 평가하는 동안 워크스페이스가 삭제되면 행도 함께 지워집니다. 예외를 던지면 같은 배치의 나머지 결과도 기록되지 않으므로 무시합니다. */
  @Transactional
  void record(Claim claim, SignalUrgencyAttempt.Result result) {
    SignalUrgencyEvaluation evaluation = repository.lockById(claim.id()).orElse(null);
    if (evaluation == null || !evaluation.isClaimedBy(claim.claimToken())) {
      log.info("삭제되었거나 claim이 만료된 시급도 평가 결과를 무시합니다. id={}", claim.id());
      return;
    }
    if (result.outcome() == EvaluationOutcome.EVALUATED) {
      evaluation.complete(result.urgency());
      return;
    }
    LlmExecutionProperties execution = properties.execution();
    if (evaluation.isExhausted(execution.maxAttempts())) {
      fail(evaluation);
      return;
    }
    evaluation.scheduleRetry(
        repository.currentDatabaseTime().plus(execution.backoffFor(evaluation.getAttemptCount())));
  }

  private static void fail(SignalUrgencyEvaluation evaluation) {
    evaluation.fail();
    log.warn("재시도를 모두 소진해 시급도 평가를 종료합니다. signalId={}", evaluation.getSignalId());
  }

  record Claim(UUID id, UUID claimToken, String signalJson) {}
}
