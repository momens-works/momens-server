package works.momens.server.minsu.digest;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.minsu.llm.LlmExecutionProperties;
import works.momens.server.minsu.llm.MinsuJson;

@Slf4j
@Component
class SignalDigestGenerationLedger {

  private final SignalDigestGenerationRepository repository;
  private final MinsuSignalDigestProperties properties;
  private final MinsuJson json;
  private final SignalDigestObservability observability;

  SignalDigestGenerationLedger(
      SignalDigestGenerationRepository repository,
      MinsuSignalDigestProperties properties,
      MinsuJson json,
      SignalDigestObservability observability) {
    this.repository = repository;
    this.properties = properties;
    this.json = json;
    this.observability = observability;
  }

  @Transactional
  List<ClaimedGeneration> claimDue(int limit) {
    List<SignalDigestGeneration> due = new ArrayList<>(repository.lockExpiredProcessing(limit));
    if (due.size() < limit) {
      due.addAll(repository.lockDuePending(limit - due.size()));
    }
    if (due.isEmpty()) {
      return List.of();
    }
    LlmExecutionProperties execution = properties.execution();
    Instant now = repository.currentDatabaseTime();
    Instant leaseExpiresAt = now.plus(execution.lease());
    List<ClaimedGeneration> claimed = new ArrayList<>();
    for (SignalDigestGeneration digest : due) {
      // 브리프에서는 당일의 요약 문단만 조회하므로, 요약 대상 시간 범위가 종료된 행은 LLM을 호출하지 않고 종료 처리합니다.
      if (digest.isPastDeadline(now)) {
        complete(digest, CompletionReason.DEADLINE_EXCEEDED);
        continue;
      }
      // 마지막 시도를 claim한 이후 결과를 기록하기 전에 프로세스가 종료된 행입니다. 다시 claim하면 최대 시도 횟수를 초과하므로,
      // 새로운 입력이 접수되지 않았다면 종료 처리합니다.
      if (digest.isExhausted(execution.maxAttempts())) {
        if (!digest.requeueIfNewerInput(now)) {
          complete(digest, CompletionReason.RETRY_EXHAUSTED);
          continue;
        }
      }
      UUID claimToken = UUID.randomUUID();
      digest.claim(claimToken, leaseExpiresAt);
      claimed.add(new ClaimedGeneration(digest.getId(), claimToken, signalsOf(digest)));
    }
    return claimed;
  }

  /** 생성하는 동안 워크스페이스가 삭제되면 행도 함께 지워집니다. 예외를 던지면 같은 배치의 나머지 결과도 기록되지 않으므로 무시합니다. */
  @Transactional
  void record(ClaimedGeneration claim, SignalDigestAttempt.Result result) {
    SignalDigestGeneration digest = repository.lockById(claim.id()).orElse(null);
    if (digest == null) {
      log.info("삭제된 요약 문단의 생성 결과를 무시합니다. id={}", claim.id());
      return;
    }
    if (!digest.isClaimedBy(claim.claimToken())) {
      log.warn("만료된 claim의 요약 문단 생성 결과를 무시합니다. id={}", claim.id());
      return;
    }
    Instant now = repository.currentDatabaseTime();
    if (digest.isPastDeadline(now)) {
      complete(digest, CompletionReason.DEADLINE_EXCEEDED);
      return;
    }
    switch (result.outcome()) {
      case GENERATED -> {
        digest.storeSummary(result.summary());
        completeUnlessNewerInput(digest, now, CompletionReason.GENERATED);
      }
      case INSUFFICIENT_CONTEXT ->
          completeUnlessNewerInput(digest, now, CompletionReason.INSUFFICIENT_CONTEXT);
      case INVALID_CONFIG -> completeUnlessNewerInput(digest, now, CompletionReason.INVALID_CONFIG);
      case TIMEOUT, PROVIDER_ERROR, INVALID_OUTPUT -> scheduleRetryOrExhaust(digest, now);
      default -> throw new IllegalStateException("처리되지 않은 요약 문단 생성 결과입니다: " + result.outcome());
    }
  }

  private void scheduleRetryOrExhaust(SignalDigestGeneration digest, Instant now) {
    LlmExecutionProperties execution = properties.execution();
    if (digest.isExhausted(execution.maxAttempts())) {
      completeUnlessNewerInput(digest, now, CompletionReason.RETRY_EXHAUSTED);
      return;
    }
    digest.scheduleRetry(now.plus(execution.backoffFor(digest.getAttemptCount())));
  }

  private void completeUnlessNewerInput(
      SignalDigestGeneration digest, Instant now, CompletionReason reason) {
    if (!digest.requeueIfNewerInput(now)) {
      complete(digest, reason);
    }
  }

  private void complete(SignalDigestGeneration digest, CompletionReason reason) {
    digest.complete(reason);
    observability.recordCompletion(reason, digest.getAttemptCount());
  }

  private List<SignalDigestInput.Signal> signalsOf(SignalDigestGeneration digest) {
    return json.read(digest.getInputSnapshot(), SignalDigestInput.Signal[].class)
        .map(Arrays::asList)
        .orElseGet(List::of);
  }

  record ClaimedGeneration(UUID id, UUID claimToken, List<SignalDigestInput.Signal> signals) {}
}
