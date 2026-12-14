package works.momens.server.minsu.draft.generation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import works.momens.server.minsu.SignalTaskDraftInput;
import works.momens.server.minsu.TaskDraft;
import works.momens.server.minsu.draft.config.MinsuAsyncProperties;
import works.momens.server.minsu.llm.LlmExecutionProperties;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskRole;

/**
 * task draft 실행기가 시도 결과를 task draft 결과로 바꾸고 자기 이름으로 지표를 내는지 검증한다.
 *
 * <p>상한·포화·hung 증감은 {@code LlmAttemptExecutorTest}가 검증한다.
 */
class AsyncTaskDraftExecutorTest {

  private static final Duration PROVIDER_TIMEOUT = Duration.ofMillis(50);
  private static final Duration ATTEMPT_TIMEOUT = Duration.ofMillis(100);

  private final TaskDraftAttempt attempt = mock(TaskDraftAttempt.class);
  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private final AsyncTaskDraftExecutor executor =
      new AsyncTaskDraftExecutor(
          attempt,
          new MinsuAsyncProperties(
              true,
              true,
              Duration.ofMinutes(10),
              Duration.ofMinutes(1),
              new LlmExecutionProperties(
                  PROVIDER_TIMEOUT,
                  ATTEMPT_TIMEOUT,
                  Duration.ofSeconds(1),
                  2,
                  List.of(Duration.ofSeconds(1)),
                  2)),
          meterRegistry);

  @AfterEach
  void shutdown() {
    executor.destroy();
  }

  @Test
  @DisplayName("비동기 모드와 SDK timeout으로 시도하고 그 draft와 결과를 돌려준다")
  void runsAttemptInAsynchronousMode() {
    TaskDraft generated = new TaskDraft("생성된 제목", TaskRole.PM, TaskPriority.HIGH);
    when(attempt.run(any(), eq(GenerationMode.ASYNCHRONOUS), eq(PROVIDER_TIMEOUT)))
        .thenReturn(new TaskDraftAttempt.Result(generated, GenerationOutcome.GENERATED));

    List<AsyncGenerationResult> results = executor.executeAll(List.of(input("입력 제목")));

    assertThat(results)
        .containsExactly(new AsyncGenerationResult(generated, GenerationOutcome.GENERATED));
  }

  @Test
  @DisplayName("상한을 넘긴 시도는 고정 fallback draft와 함께 timeout으로 판정한다")
  void mapsTimeoutToFallbackDraft() {
    when(attempt.run(any(), any(), any()))
        .thenAnswer(invocation -> {
          Thread.sleep(Duration.ofSeconds(10));
          return null;
        });

    List<AsyncGenerationResult> results = executor.executeAll(List.of(input("멈춘 호출")));

    // 원장은 이를 retryable로 보고 백오프 뒤 다시 집는다. 실패해도 tasks가 갖는 draft의 품질 하한은
    // 내려가지 않는다.
    assertThat(results)
        .containsExactly(
            new AsyncGenerationResult(
                TaskDraftAttempt.fallbackOf(input("멈춘 호출")), GenerationOutcome.TIMEOUT));
  }

  @Test
  @DisplayName("예상하지 못한 예외로 끝난 시도는 고정 fallback draft와 함께 provider 오류로 판정한다")
  void mapsUnexpectedExceptionToProviderError() {
    when(attempt.run(any(), any(), any())).thenThrow(new IllegalStateException("예상하지 못한 오류"));

    List<AsyncGenerationResult> results = executor.executeAll(List.of(input("오류")));

    assertThat(results)
        .containsExactly(
            new AsyncGenerationResult(
                TaskDraftAttempt.fallbackOf(input("오류")), GenerationOutcome.PROVIDER_ERROR));
  }

  @Test
  @DisplayName("실행기 상태와 hung 시도 수를 task draft 이름으로 낸다")
  void publishesMetricsUnderTaskDraftNames() {
    assertThat(meterRegistry.get("momens.minsu.task.draft.drain.hung.attempts").gauge().value())
        .isZero();
    assertThat(meterRegistry.get("executor.active").tag("name", "minsu-draft-drain").gauge())
        .isNotNull();
  }

  private static SignalTaskDraftInput input(String title) {
    return new SignalTaskDraftInput(title, "risk", "카드 결제 실패가 늘었다", null, List.of());
  }
}
