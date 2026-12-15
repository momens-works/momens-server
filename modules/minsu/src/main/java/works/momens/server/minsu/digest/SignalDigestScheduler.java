package works.momens.server.minsu.digest;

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
@ConditionalOnProperty(name = "momens.minsu.signal-digest.enabled", havingValue = "true")
class SignalDigestScheduler {

  private final SignalDigestGenerationLedger ledger;
  private final SignalDigestExecutor executor;
  private final LlmConfigStatus llmStatus;

  /**
   * 마지막으로 예외 없이 끝난 주기 시각. 이 값이 자라면 스케줄러가 멈췄거나 주기가 계속 예외로 끝나는 것이다. LLM 설정 무효, 빈 슬롯 없음, LLM 호출 실패는
   * 예외가 아니므로 이 값으로 보이지 않는다.
   *
   * <p>이 빈은 {@code enabled} 설정을 따라 등록되므로 기능을 끄면 지표도 사라진다. 지표가 없는 것을 정지로 읽으면 안 된다.
   */
  private volatile long lastSuccessNanos = System.nanoTime();

  SignalDigestScheduler(
      SignalDigestGenerationLedger ledger,
      SignalDigestExecutor executor,
      LlmConfigStatus llmStatus,
      MeterRegistry meterRegistry) {
    this.ledger = ledger;
    this.executor = executor;
    this.llmStatus = llmStatus;
    Gauge.builder(
            "momens.minsu.signal.digest.heartbeat.age", this, SignalDigestScheduler::heartbeatAge)
        .baseUnit("seconds")
        .register(meterRegistry);
  }

  @Scheduled(fixedDelayString = "1s")
  void run() {
    try {
      runPass();
      // 예외 없이 끝난 주기만 갱신한다. 실패한 주기에도 갱신하면 매 주기 실패하는 상태가 정상으로 보인다.
      lastSuccessNanos = System.nanoTime();
    } catch (RuntimeException e) {
      log.error("요약 문단 생성 스케줄러 실행에 실패했습니다", e);
    }
  }

  private double heartbeatAge() {
    return (System.nanoTime() - lastSuccessNanos) / 1_000_000_000.0;
  }

  void runPass() {
    if (!llmStatus.valid()) {
      // LLM 설정 오류로 인해 기존에 접수된 생성 요청이 유실되지 않도록 설정이 복구될 때까지 생성 요청을 유지합니다.
      return;
    }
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
