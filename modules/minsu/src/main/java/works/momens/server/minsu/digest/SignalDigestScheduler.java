package works.momens.server.minsu.digest;

import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(name = "momens.minsu.signal-digest.enabled", havingValue = "true")
class SignalDigestScheduler {

  private final SignalDigestGenerationLedger ledger;
  private final SignalDigestExecutor executor;

  SignalDigestScheduler(SignalDigestGenerationLedger ledger, SignalDigestExecutor executor) {
    this.ledger = ledger;
    this.executor = executor;
  }

  @Scheduled(fixedDelayString = "1s")
  void run() {
    try {
      runPass();
    } catch (RuntimeException e) {
      log.error("요약 문단 생성 스케줄러 실행에 실패했습니다", e);
    }
  }

  void runPass() {
    int slots = executor.availableSlots();
    if (slots == 0) {
      return;
    }
    List<SignalDigestGenerationLedger.ClaimedGeneration> claims = ledger.claimDue(slots);
    if (claims.isEmpty()) {
      return;
    }
    List<SignalDigestAttempt.Result> results =
        executor.executeAll(
            claims.stream().map(SignalDigestGenerationLedger.ClaimedGeneration::signals).toList());
    for (int i = 0; i < claims.size(); i++) {
      ledger.record(claims.get(i), results.get(i));
    }
  }
}
