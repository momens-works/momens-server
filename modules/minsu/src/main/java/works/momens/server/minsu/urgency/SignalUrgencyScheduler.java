package works.momens.server.minsu.urgency;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import works.momens.server.minsu.llm.LlmConfigStatus;

@Slf4j
@Component
@ConditionalOnProperty(name = "momens.minsu.signal-urgency.enabled", havingValue = "true")
class SignalUrgencyScheduler {

  private final SignalUrgencyEvaluationLedger ledger;
  private final SignalUrgencyExecutor executor;
  private final LlmConfigStatus llmStatus;

  /** 마지막으로 예외 없이 끝난 주기 시각. 기능을 끄면 이 빈과 지표가 함께 사라진다. */
  private volatile long lastSuccessNanos = System.nanoTime();

  SignalUrgencyScheduler(
      SignalUrgencyEvaluationLedger ledger,
      SignalUrgencyExecutor executor,
      LlmConfigStatus llmStatus,
      MeterRegistry meterRegistry) {
    this.ledger = ledger;
    this.executor = executor;
    this.llmStatus = llmStatus;
    Gauge.builder(
            "momens.minsu.signal.urgency.heartbeat.age",
            this,
            scheduler -> (System.nanoTime() - scheduler.lastSuccessNanos) / 1_000_000_000.0)
        .baseUnit("seconds")
        .register(meterRegistry);
  }

  @Scheduled(fixedDelayString = "1s")
  void run() {
    try {
      runPass();
      lastSuccessNanos = System.nanoTime();
    } catch (RuntimeException e) {
      log.error("시급도 평가 스케줄러 실행에 실패했습니다", e);
    }
  }

  void runPass() {
    // LLM 설정이 잘못된 동안에는 시도 횟수를 쓰지 않고 접수된 평가를 유지합니다.
    if (!llmStatus.valid()) {
      return;
    }
    int slots = executor.availableSlots();
    if (slots == 0) {
      return;
    }
    List<SignalUrgencyEvaluationLedger.Claim> claims = ledger.claimDue(slots);
    List<SignalUrgencyAttempt.Result> results =
        executor.executeAll(
            claims.stream().map(SignalUrgencyEvaluationLedger.Claim::signalJson).toList());
    for (int i = 0; i < claims.size(); i++) {
      ledger.record(claims.get(i), results.get(i));
    }
  }
}
