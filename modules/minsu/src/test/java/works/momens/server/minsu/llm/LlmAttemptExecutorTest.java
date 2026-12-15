package works.momens.server.minsu.llm;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 시도 전체를 감싸는 wall-clock 상한과 포화 동작을 검증한다.
 *
 * <p>핵심은 <b>interrupt를 무시하는 호출</b>이다. SDK나 ADC 호출이 interrupt에 응답하지 않으면 {@code cancel(true)}는 효과가 없고
 * underlying thread는 계속 점유된다. 상한이 하는 일은 호출을 취소하는 것이 아니라 <b>호출자를 대기에서 푸는 것</b>이고, 그래야 원장에 결과를 남겨
 * 재시도로 넘길 수 있다. 아래 fake는 그 성질을 그대로 흉내 낸다.
 */
class LlmAttemptExecutorTest {

  private static final String NAME = "test-llm";
  private static final String HUNG_METRIC = "test.llm.hung.attempts";
  private static final Duration ATTEMPT_TIMEOUT = Duration.ofMillis(300);
  private static final int CONCURRENCY = 2;

  private final CountDownLatch release = new CountDownLatch(1);
  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private LlmAttemptExecutor executor;

  @AfterEach
  void releaseHungAttempts() {
    release.countDown();
    if (executor != null) {
      executor.shutdown();
    }
  }

  @Test
  @DisplayName("결과를 입력과 같은 순서로 돌려준다")
  void preservesInputOrder() {
    executor = executor(meterRegistry);

    List<String> results = executeAll(List.of("첫째", "둘째"), input -> input + " 완료");

    // 호출자는 결과를 claim 목록과 짝지어 원장에 기록한다. 순서가 어긋나면 다른 작업의 결과가 기록된다.
    assertThat(results).containsExactly("첫째 완료", "둘째 완료");
  }

  @Test
  @DisplayName("상한을 넘긴 시도는 결과를 버리고 호출자가 정한 timeout 결과로 판정한다")
  void abandonsAttemptPastWallClockLimit() {
    executor = executor(meterRegistry);

    long startedAt = System.nanoTime();
    List<String> results = executeAll(List.of("멈춘 호출"), input -> blockIgnoringInterrupt());

    assertThat(results).containsExactly("timeout:멈춘 호출");
    assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
        .isLessThan(ATTEMPT_TIMEOUT.multipliedBy(4));
  }

  @Test
  @DisplayName("예상하지 못한 예외로 끝난 시도는 호출자가 정한 failed 결과로 판정한다")
  void treatsUnexpectedExceptionAsFailed() {
    executor = executor(meterRegistry);

    List<String> results =
        executeAll(
            List.of("오류"),
            input -> {
              throw new IllegalStateException("예상하지 못한 오류");
            });

    assertThat(results).containsExactly("failed:오류");
  }

  @Test
  @DisplayName("멈춘 호출은 슬롯을 계속 점유하고 그만큼 claim 가능 수가 줄어든다")
  void hungAttemptsConsumeSlotsUntilRestart() {
    executor = executor(meterRegistry);
    assertThat(executor.availableSlots()).isEqualTo(CONCURRENCY);

    executeAll(List.of("하나", "둘"), input -> blockIgnoringInterrupt());

    // 상한이 지나 호출자는 풀려났지만 interrupt를 무시하는 호출은 여전히 스레드를 잡고 있다. 설계가
    // 수용한 포화가 이 상태다. 슬롯이 0이면 다음 주기는 아무것도 claim하지 않으므로, 실행하지도
    // 못할 작업이 시도 횟수만 소모하는 일은 생기지 않는다.
    assertThat(executor.availableSlots()).isZero();

    // 복구 수단은 Pod 재시작이다. 원장이 durable하므로 새 프로세스가 pending과 lease 만료분을 그대로
    // 이어받는다(MinsuDrainRestartRecoveryIntegrationTest가 그 부분을 본다).
    LlmAttemptExecutor restarted = executor(new SimpleMeterRegistry());
    try {
      assertThat(restarted.availableSlots()).isEqualTo(CONCURRENCY);
    } finally {
      restarted.shutdown();
    }
  }

  @Test
  @DisplayName("상한을 넘긴 시도를 hung으로 세고, 뒤늦게 돌아오면 되돌리고 슬롯을 회수한다")
  void tracksHungAttemptsUntilTheyReturn() throws InterruptedException {
    executor = executor(meterRegistry);

    executeAll(List.of("하나", "둘"), input -> blockIgnoringInterrupt());

    assertThat(hungAttempts()).isEqualTo(2);

    // 늦게라도 돌아오면 슬롯이 회수된다. 실행 스레드와 대기 스레드가 결말을 한 번만 가져가지 않으면
    // 이 값이 늘기만 하고 줄지 않는다.
    release.countDown();
    assertThat(awaitHungAttempts(0)).isZero();
    assertThat(awaitAvailableSlots(CONCURRENCY)).isEqualTo(CONCURRENCY);
  }

  @Test
  @DisplayName("시작하기 전에 상한이 지나 취소된 시도는 hung으로 세지 않는다")
  void doesNotCountAttemptCancelledBeforeStart() throws InterruptedException {
    executor = executor(meterRegistry);

    // 슬롯은 둘인데 셋을 넘긴다. 셋째는 대기열에 있다가 시작하기 전에 취소된다.
    List<String> results = executeAll(List.of("하나", "둘", "셋"), input -> blockIgnoringInterrupt());

    assertThat(results).containsExactly("timeout:하나", "timeout:둘", "timeout:셋");
    // 실행되지 않은 시도는 돌아와서 차감할 기회가 없으므로, 세면 값이 영구히 남는다.
    assertThat(hungAttempts()).isEqualTo(2);

    release.countDown();
    assertThat(awaitHungAttempts(0)).isZero();
  }

  @Test
  @DisplayName("빈 슬롯을 넘지 않는 배치는 모두 즉시 시작하고 배치 전체가 하나의 상한을 받는다")
  void everySubmittedAttemptStartsImmediatelyUnderOneDeadline() {
    executor = executor(meterRegistry);
    AtomicInteger started = new AtomicInteger();

    long startedAt = System.nanoTime();
    executeAll(
        List.of("하나", "둘"),
        input -> {
          started.incrementAndGet();
          return blockIgnoringInterrupt();
        });

    // 슬롯 수만큼만 제출하므로 두 시도가 나란히 시작한다. 순차로 시작하면 뒤 시도는 상한의 남은 조각만
    // 받고, 실행되지도 않은 채 시도 횟수만 소모하는 경우가 생긴다.
    assertThat(started).hasValue(2);
    // 상한은 시도마다가 아니라 배치 제출 시각부터 한 번 잰다. 시도마다 재면 배치 전체의 대기가 lease를
    // 넘겨 같은 작업이 중복 호출될 수 있다.
    assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
        .isLessThan(ATTEMPT_TIMEOUT.multipliedBy(2));
  }

  @Test
  @DisplayName("interrupt에 응답하는 시도는 상한을 넘기면 취소되어 슬롯이 바로 회수된다")
  void cancelsInterruptibleAttemptPastWallClockLimit() throws InterruptedException {
    executor = executor(meterRegistry);
    CountDownLatch interrupted = new CountDownLatch(1);

    List<String> results =
        executeAll(
            List.of("취소될 호출"),
            input -> {
              try {
                Thread.sleep(Duration.ofSeconds(10));
                return "늦게 도착";
              } catch (InterruptedException e) {
                interrupted.countDown();
                return "interrupted";
              }
            });

    assertThat(results).containsExactly("timeout:취소될 호출");
    // 취소가 interrupt로 전달되어야 정상 SDK 호출이 슬롯을 놓는다. 전달되지 않으면 10초 동안 점유된다.
    assertThat(interrupted.await(1, TimeUnit.SECONDS)).isTrue();
    assertThat(awaitAvailableSlots(CONCURRENCY)).isEqualTo(CONCURRENCY);
    assertThat(awaitHungAttempts(0)).isZero();
  }

  @Test
  @DisplayName("실행기 상태 지표를 생성자에서 받은 이름의 name 태그로 낸다")
  void tagsExecutorMetricsWithName() {
    executor = executor(meterRegistry);

    executeAll(List.of("하나"), input -> blockIgnoringInterrupt());

    assertThat(meterRegistry.get("executor.active").tag("name", NAME).gauge().value()).isEqualTo(1);
  }

  private List<String> executeAll(List<String> inputs, Function<String, String> attempt) {
    return executor.executeAll(
        inputs, attempt, input -> "timeout:" + input, input -> "failed:" + input);
  }

  private static LlmAttemptExecutor executor(SimpleMeterRegistry meterRegistry) {
    return new LlmAttemptExecutor(
        NAME,
        HUNG_METRIC,
        new LlmExecutionProperties(
            Duration.ofMillis(100),
            ATTEMPT_TIMEOUT,
            Duration.ofSeconds(1),
            2,
            List.of(Duration.ofSeconds(1)),
            CONCURRENCY),
        meterRegistry);
  }

  private double hungAttempts() {
    return meterRegistry.get(HUNG_METRIC).gauge().value();
  }

  /** 멈춘 호출이 풀려나는 것은 다른 스레드에서 일어나므로 값이 내려올 때까지 짧게 기다린다. */
  private double awaitHungAttempts(double expected) throws InterruptedException {
    for (int i = 0; i < 50; i++) {
      if (hungAttempts() == expected) {
        return expected;
      }
      Thread.sleep(100);
    }
    return hungAttempts();
  }

  /** hung 수가 내려온 뒤에도 스레드가 작업을 마치기까지 잠깐 걸리므로 빈 슬롯 수도 기다린다. */
  private int awaitAvailableSlots(int expected) throws InterruptedException {
    for (int i = 0; i < 50; i++) {
      if (executor.availableSlots() == expected) {
        return expected;
      }
      Thread.sleep(100);
    }
    return executor.availableSlots();
  }

  /** interrupt에 응답하지 않는 호출. 멈춘 SDK·ADC 호출이 스레드를 놓지 않는 상황을 그대로 흉내 낸다. */
  private String blockIgnoringInterrupt() {
    boolean released = false;
    while (!released) {
      try {
        released = release.await(1, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        // 그대로 삼킨다. 이것이 이 테스트가 재현하려는 성질이다.
      }
    }
    return "늦게 도착";
  }
}
