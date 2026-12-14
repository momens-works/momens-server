package works.momens.server.minsu.draft.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import works.momens.server.minsu.llm.LlmExecutionProperties;

/**
 * timeout 부등식 {@code attempt 상한 < lease < apply_cutoff_at < read_deadline_at} 중 lease 뒤 구간을 부팅에서
 * 강제하는지 검증한다. 앞 구간은 {@code LlmExecutionPropertiesTest}가 검증한다.
 *
 * <p>lease가 apply cutoff보다 길면 회수된 작업이 반영 창을 이미 지난 뒤에 재시도된다. 관측에서 뒤늦게 드러나므로 부팅에서 막는다.
 */
class MinsuAsyncPropertiesTest {

  private static final Duration DEADLINE = Duration.ofHours(1);
  private static final Duration MARGIN = Duration.ofMinutes(5);

  @Test
  @DisplayName("잠정 기본값은 부등식을 만족한다")
  void defaultValuesSatisfyTheInequality() {
    MinsuAsyncProperties properties = properties(execution(20, 30, 60));

    LlmExecutionProperties execution = properties.execution();
    assertThat(execution.attemptTimeout()).isLessThan(execution.lease());
    assertThat(execution.lease())
        .isLessThan(properties.generationDeadline().minus(properties.applyMargin()));
  }

  @Test
  @DisplayName("lease가 apply cutoff까지의 간격 이상이면 부팅에 실패한다")
  void rejectsLeaseNotShorterThanApplyCutoffOffset() {
    // lease 만료 회수가 반영 창 밖에서 일어나면 회수해도 반영할 수 없다.
    assertThatThrownBy(() -> properties(execution(20, 30, Duration.ofMinutes(55).toSeconds())))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("lease");
  }

  private static MinsuAsyncProperties properties(LlmExecutionProperties execution) {
    return new MinsuAsyncProperties(true, true, DEADLINE, MARGIN, execution);
  }

  private static LlmExecutionProperties execution(
      long providerSeconds, long attemptSeconds, long leaseSeconds) {
    return new LlmExecutionProperties(
        Duration.ofSeconds(providerSeconds),
        Duration.ofSeconds(attemptSeconds),
        Duration.ofSeconds(leaseSeconds),
        4,
        List.of(Duration.ofSeconds(10), Duration.ofSeconds(30), Duration.ofMinutes(2)),
        4);
  }
}
