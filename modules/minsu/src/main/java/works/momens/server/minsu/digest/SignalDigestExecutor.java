package works.momens.server.minsu.digest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import works.momens.server.minsu.SignalDigestInput;

@Slf4j
@Component
class SignalDigestExecutor implements DisposableBean {

  private final SignalDigestAttempt attempt;
  private final MinsuSignalDigestProperties properties;
  private final ThreadPoolExecutor pool;

  SignalDigestExecutor(SignalDigestAttempt attempt, MinsuSignalDigestProperties properties) {
    this.attempt = attempt;
    this.properties = properties;
    int concurrency = properties.execution().concurrency();
    this.pool =
        new ThreadPoolExecutor(
            concurrency,
            concurrency,
            0L,
            TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(),
            runnable -> {
              Thread thread = new Thread(runnable, "minsu-signal-digest");
              thread.setDaemon(true);
              return thread;
            });
  }

  int availableSlots() {
    return Math.max(pool.getMaximumPoolSize() - pool.getActiveCount(), 0);
  }

  List<SignalDigestAttempt.Result> executeAll(List<List<SignalDigestInput.Signal>> inputs) {
    List<Future<SignalDigestAttempt.Result>> futures = new ArrayList<>(inputs.size());
    for (List<SignalDigestInput.Signal> signals : inputs) {
      futures.add(pool.submit(() -> attempt.run(signals)));
    }
    long deadlineNanos = System.nanoTime() + properties.execution().attemptTimeout().toNanos();
    List<SignalDigestAttempt.Result> results = new ArrayList<>(inputs.size());
    for (Future<SignalDigestAttempt.Result> future : futures) {
      results.add(await(future, deadlineNanos));
    }
    return results;
  }

  private SignalDigestAttempt.Result await(
      Future<SignalDigestAttempt.Result> future, long deadlineNanos) {
    try {
      return future.get(Math.max(deadlineNanos - System.nanoTime(), 0), TimeUnit.NANOSECONDS);
    } catch (TimeoutException e) {
      // 제한 시간을 초과한 호출은 취소를 요청하더라도 실행이 종료되지 않을 수 있습니다. 따라서 호출 결과를 기다리지 않고
      // TIMEOUT으로 처리하여 재시도할 수 있도록 합니다.
      future.cancel(true);
      return SignalDigestAttempt.Result.failed(SignalDigestOutcome.TIMEOUT);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      future.cancel(true);
      return SignalDigestAttempt.Result.failed(SignalDigestOutcome.TIMEOUT);
    } catch (ExecutionException e) {
      log.error("요약 문단 생성 중 예상하지 못한 예외가 발생했습니다", e.getCause());
      return SignalDigestAttempt.Result.failed(SignalDigestOutcome.PROVIDER_ERROR);
    }
  }

  @Override
  public void destroy() {
    pool.shutdownNow();
  }
}
