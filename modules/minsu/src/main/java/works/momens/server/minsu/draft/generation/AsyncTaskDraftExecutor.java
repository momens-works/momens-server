package works.momens.server.minsu.draft.generation;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import works.momens.server.minsu.SignalTaskDraftInput;
import works.momens.server.minsu.draft.config.MinsuAsyncProperties;
import works.momens.server.minsu.llm.LlmAttemptExecutor;
import works.momens.server.minsu.llm.LlmExecutionProperties;

/** task draft 비동기 경로의 실행기. 상한·포화·종료 동작은 {@link LlmAttemptExecutor}가 정한다. */
@Component
public class AsyncTaskDraftExecutor implements DisposableBean {

  private final TaskDraftAttempt attempt;
  private final LlmExecutionProperties execution;
  private final LlmAttemptExecutor executor;

  AsyncTaskDraftExecutor(
      TaskDraftAttempt attempt, MinsuAsyncProperties asyncProperties, MeterRegistry meterRegistry) {
    this.attempt = attempt;
    this.execution = asyncProperties.execution();
    this.executor =
        new LlmAttemptExecutor(
            "minsu-draft-drain",
            "momens.minsu.task.draft.drain.hung.attempts",
            execution,
            meterRegistry);
  }

  /** 지금 즉시 시작할 수 있는 시도 수. 멈춘 호출이 점유한 슬롯은 여기서 빠진다. */
  public int availableSlots() {
    return executor.availableSlots();
  }

  /**
   * 시도를 병렬로 실행하고 입력과 같은 순서로 결과를 돌려준다. 호출자는 {@link #availableSlots()} 이하만 넘겨야 한다.
   *
   * <p>상한을 넘긴 시도는 {@code TIMEOUT}, 예상하지 못한 예외로 끝난 시도는 {@code PROVIDER_ERROR}로 판정한다. 원장은 둘 다
   * retryable로 보고 백오프 뒤 다시 집는다. 어느 쪽이든 fallback draft를 함께 돌려준다.
   */
  public List<AsyncGenerationResult> executeAll(List<SignalTaskDraftInput> inputs) {
    return executor.executeAll(
        inputs,
        input -> {
          TaskDraftAttempt.Result result =
              attempt.run(input, GenerationMode.ASYNCHRONOUS, execution.providerTimeout());
          return new AsyncGenerationResult(result.draft(), result.outcome());
        },
        input ->
            new AsyncGenerationResult(
                TaskDraftAttempt.fallbackOf(input), GenerationOutcome.TIMEOUT),
        input ->
            new AsyncGenerationResult(
                TaskDraftAttempt.fallbackOf(input), GenerationOutcome.PROVIDER_ERROR));
  }

  @Override
  public void destroy() {
    executor.shutdown();
  }
}
