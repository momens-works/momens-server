package works.momens.server.minsu.llm;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.binder.jvm.ExecutorServiceMetrics;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;

/**
 * 원장 기반 비동기 LLM 호출의 실행기. 호출 용도마다 하나씩 만든다.
 *
 * <p>SDK timeout만으로는 부족하다. {@code HttpOptions.timeout}은 OkHttp {@code Call} 구간에만 걸리고 ADC 탐색·client
 * 생성·token refresh는 그 밖이라, 전단에서 멈춘 호출은 아무도 기다리지 않는 비동기에서 그대로 남는다. 그래서 <b>시도 전체를 감싸는 wall-clock
 * 상한</b>을 둔다. 상한을 넘기면 결과를 버리고 호출자가 정한 timeout 결과로 판정해 원장이 재시도할 수 있게 한다.
 *
 * <p><b>이 상한이 호출을 실제로 취소하지는 못한다.</b> {@code cancel(true)}가 보내는 interrupt에 SDK나 ADC 호출이 응답하지 않으면
 * underlying thread는 계속 점유된다. {@code GoogleGenAiLlmClient}는 동기 {@code generateContent}를 호출하고 최초
 * client 생성을 {@code synchronized} 블록에서 수행하므로, 첫 생성이 멈추면 뒤따르는 호출도 같은 monitor에서 막힐 수 있다.
 *
 * <p>따라서 <b>포화 가능성을 수용한다.</b> 취소 가능한 transport로 바꾸거나 시도를 별도 프로세스로 격리하는 방안은 얻는 것이 이미 이상 상황인 경우의 복구
 * 시간 단축뿐이다. 대신 포화를 복구할 수 있게 한다. 원장이 durable하므로 Pod를 재시작하면 {@code pending}과 lease 만료분을 그대로 이어서 처리하고
 * 유실은 없다.
 *
 * <p>{@link #availableSlots()}를 밖으로 내보내는 이유가 여기에 있다. 호출자는 빈 슬롯 수만큼만 claim해야 한다. 더 집으면 실행되지 못한 작업이
 * 상한을 그냥 흘려보내 시도 횟수만 소모한다. 슬롯이 비어 있는 만큼만 제출하므로 제출된 시도는 모두 즉시 시작하고, 배치 단위 대기가 곧 시도별 상한이 된다.
 */
@Slf4j
public final class LlmAttemptExecutor {

  private final String name;
  private final Duration attemptTimeout;
  private final ThreadPoolExecutor pool;

  /**
   * 상한을 넘겼는데도 아직 반환하지 않은 시도 수.
   *
   * <p>{@link #availableSlots()}는 {@code activeCount}를 사용하므로 이 시도들은 반환할 때까지 슬롯을 점유한다. 동시성 상한만큼 점유하면
   * claim이 멈춘다. 재시도와 슬롯 포화를 구분하기 위해 시도 횟수 분포와 함께 본다.
   */
  private final AtomicInteger hungAttempts = new AtomicInteger();

  /**
   * @param name thread 이름이자 {@code executor.*} 지표의 {@code name} 태그. 호출 용도마다 달라야 한다
   * @param hungAttemptsMetric 상한을 넘긴 뒤 반환하지 않은 시도 수 gauge의 이름
   */
  public LlmAttemptExecutor(
      String name,
      String hungAttemptsMetric,
      LlmExecutionProperties execution,
      MeterRegistry meterRegistry) {
    this.name = name;
    this.attemptTimeout = execution.attemptTimeout();
    int concurrency = execution.concurrency();
    this.pool =
        new ThreadPoolExecutor(
            concurrency,
            concurrency,
            0L,
            TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(),
            runnable -> {
              Thread thread = new Thread(runnable, name);
              thread.setDaemon(true);
              return thread;
            });
    // active·queued·completed·queue·pool 상태를 Micrometer 표준 이름으로 낸다. 직접 gauge를 만들면
    // 이름만 우리 것이 되고 의미는 같아진다. monitor()가 아니라 bindTo()를 쓰는 이유는 전자가 실행기를
    // 감싼 ExecutorService를 돌려주기 때문이다. 이 클래스는 ThreadPoolExecutor의 activeCount로 빈
    // 슬롯을 세므로 래퍼로 바꾸면 availableSlots()가 성립하지 않는다.
    new ExecutorServiceMetrics(pool, name, Tags.empty()).bindTo(meterRegistry);
    Gauge.builder(hungAttemptsMetric, hungAttempts, AtomicInteger::get).register(meterRegistry);
  }

  /** 지금 즉시 시작할 수 있는 시도 수. 멈춘 호출이 점유한 슬롯은 여기서 빠진다. */
  public int availableSlots() {
    return Math.max(pool.getMaximumPoolSize() - pool.getActiveCount(), 0);
  }

  /**
   * 시도를 병렬로 실행하고 입력과 같은 순서로 결과를 돌려준다. 호출자는 {@link #availableSlots()} 이하만 넘겨야 한다.
   *
   * @param attempt 시도 하나. 실패는 예외가 아니라 결과로 돌려줘야 한다
   * @param timedOut 상한을 넘겼거나 종료 중이라 결과를 버린 시도의 결과. 원장이 재시도할 수 있는 값이어야 한다
   * @param failed {@code attempt}가 예상하지 못한 예외로 끝난 시도의 결과. 원장이 재시도할 수 있는 값이어야 한다
   */
  public <I, R> List<R> executeAll(
      List<I> inputs, Function<I, R> attempt, Function<I, R> timedOut, Function<I, R> failed) {
    List<Future<R>> futures = new ArrayList<>(inputs.size());
    List<AttemptState> states = new ArrayList<>(inputs.size());
    for (I input : inputs) {
      AttemptState state = new AttemptState();
      states.add(state);
      futures.add(
          pool.submit(() -> {
            if (!state.start()) {
              // 시작하기 전에 대기 쪽이 포기했다. 결과는 읽히지 않는다.
              return null;
            }
            try {
              return attempt.apply(input);
            } finally {
              state.finish();
            }
          }));
    }
    long startedAtNanos = System.nanoTime();
    long deadlineNanos = startedAtNanos + attemptTimeout.toNanos();
    List<R> results = new ArrayList<>(inputs.size());
    for (int i = 0; i < futures.size(); i++) {
      I input = inputs.get(i);
      results.add(
          await(
              futures.get(i),
              states.get(i),
              startedAtNanos,
              deadlineNanos,
              () -> timedOut.apply(input),
              () -> failed.apply(input)));
    }
    return results;
  }

  private <R> R await(
      Future<R> future,
      AttemptState state,
      long startedAtNanos,
      long deadlineNanos,
      Supplier<R> timedOut,
      Supplier<R> failed) {
    try {
      return future.get(Math.max(deadlineNanos - System.nanoTime(), 0), TimeUnit.NANOSECONDS);
    } catch (TimeoutException e) {
      // interrupt를 무시하는 호출이면 이 취소는 효과가 없고 슬롯은 계속 점유된다. 그래도 호출자는 대기에서
      // 풀려나 원장에 결과를 남길 수 있다.
      future.cancel(true);
      state.abandon();
      // 기준은 제출 시각이다. deadline을 기준으로 재면 초과분(거의 0)이 찍혀 상한 값을 조정할 때
      // 근거가 되지 못한다.
      log.warn(
          "LLM 비동기 시도가 wall-clock 상한을 넘겨 결과를 버립니다 executor={} durationMs={}",
          name,
          elapsedMillis(startedAtNanos));
      return timedOut.get();
    } catch (InterruptedException e) {
      // 종료 중이다. 원장은 processing으로 남고 lease 만료 후 다음 인스턴스가 회수한다.
      Thread.currentThread().interrupt();
      future.cancel(true);
      state.abandon();
      return timedOut.get();
    } catch (ExecutionException e) {
      // 시도는 실패를 결과로 돌려주므로 여기까지 오는 것은 예상하지 못한 오류다. 재시도 가능한 것으로
      // 보고 원장에 맡긴다.
      log.error("LLM 비동기 시도가 예기치 못한 예외로 끝났습니다 executor={}", name, e.getCause());
      return failed.get();
    }
  }

  /**
   * 시도 하나의 시작·종료·포기를 실행 스레드와 대기 스레드가 같은 lock 안에서 기록한다.
   *
   * <p>hung은 시작했지만 끝나지 않은 채 포기한 시도만 센다. 시작 전에 포기한 시도는 {@code cancel}로 실행되지 않아 차감할 기회가 없으므로 세지 않는다.
   * 포기와 증가를 한 lock 안에서 하므로, 포기 직후 돌아온 시도가 증가보다 먼저 차감해 값이 음수가 되는 일도 없다.
   */
  private final class AttemptState {

    private boolean started;
    private boolean finished;
    private boolean abandoned;

    /** 포기되지 않았으면 시작으로 기록하고 실행을 허락한다. */
    synchronized boolean start() {
      if (abandoned) {
        return false;
      }
      started = true;
      return true;
    }

    synchronized void finish() {
      finished = true;
      if (abandoned) {
        // 대기 쪽이 상한으로 포기한 시도가 뒤늦게 돌아왔다. 슬롯이 회수된다.
        hungAttempts.decrementAndGet();
      }
    }

    synchronized void abandon() {
      if (abandoned || finished) {
        return;
      }
      abandoned = true;
      if (started) {
        hungAttempts.incrementAndGet();
      }
    }
  }

  private static long elapsedMillis(long startedAtNanos) {
    return Duration.ofNanos(System.nanoTime() - startedAtNanos).toMillis();
  }

  /**
   * 종료 시 멈춘 호출을 기다리지 않는다.
   *
   * <p>{@code shutdownNow}가 보내는 interrupt를 무시하는 호출이 있어도 daemon thread라 JVM 종료를 막지 않는다. 진행 중이던 작업은
   * 원장에 {@code processing}으로 남아 lease 만료 후 회수된다. 종료 시점에 유실되는 것은 실행 중이던 시도뿐이고 원장은 그대로다.
   */
  public void shutdown() {
    pool.shutdownNow();
  }
}
