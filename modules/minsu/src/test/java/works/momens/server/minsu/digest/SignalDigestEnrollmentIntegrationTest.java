package works.momens.server.minsu.digest;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.minsu.llm.MinsuJson;
import works.momens.server.workspace.WorkspaceSeedSql;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
class SignalDigestEnrollmentIntegrationTest extends AbstractPostgresIntegrationTest {

  // 테스트 실행 시점과 관계없이 요약 대상 시간 범위의 종료 여부가 달라지지 않도록 충분히 먼 미래와 과거의 시간 범위를 사용합니다.
  private static final Instant ACTIVE_FROM = Instant.parse("2099-01-01T21:00:00Z");
  private static final Instant ACTIVE_TO = Instant.parse("2099-01-02T21:00:00Z");
  private static final Instant ENDED_FROM = Instant.parse("2000-01-01T21:00:00Z");
  private static final Instant ENDED_TO = Instant.parse("2000-01-02T21:00:00Z");

  @Autowired private SignalDigestGenerationRepository repository;
  @Autowired private TestEntityManager entityManager;

  @Test
  @DisplayName("기능이 비활성화된 경우 생성 요청을 접수해도 요약 문단 행을 생성하지 않는다")
  void disabledEnrollmentLeavesNoDigest() {
    SignalDigestInput input = input(ACTIVE_FROM, ACTIVE_TO, "title");

    generator(false).enroll(input);

    assertThat(rowsOf(input)).isEmpty();
  }

  @Test
  @DisplayName("동일한 시간 범위에 생성 요청을 다시 접수하면 기존 생성 작업에 최신 입력을 반영한다")
  void reEnrollmentKeepsOneRowWithLatestInput() {
    SignalDigestInput first = input(ACTIVE_FROM, ACTIVE_TO, "first");
    SignalDigestInput second =
        new SignalDigestInput(
            first.workspaceId(),
            first.projectId(),
            ACTIVE_FROM,
            ACTIVE_TO,
            List.of(new SignalDigestInput.Signal("risk", "second", "description", null)));

    generator(true).enroll(first);
    generator(true).enroll(second);

    assertThat(rowsOf(first))
        .singleElement()
        .satisfies(digest -> {
          assertThat(digest.getInputVersion()).isEqualTo(2);
          assertThat(digest.getInputSnapshot()).contains("second");
        });
  }

  @Test
  @DisplayName("요약 대상 시간 범위가 종료된 경우 생성 요청을 접수하지 않는다")
  void endedRangeIsNotEnrolled() {
    SignalDigestInput input = input(ENDED_FROM, ENDED_TO, "title");

    generator(true).enroll(input);

    assertThat(rowsOf(input)).isEmpty();
  }

  private DefaultSignalDigestGenerator generator(boolean enabled) {
    return new DefaultSignalDigestGenerator(
        repository,
        new MinsuSignalDigestProperties(enabled, SignalDigestTestSettings.EXECUTION),
        new MinsuJson());
  }

  private List<SignalDigestGeneration> rowsOf(SignalDigestInput input) {
    return repository.findAll().stream()
        .filter(digest -> digest.getProjectId().equals(input.projectId()))
        .toList();
  }

  private SignalDigestInput input(Instant coveredFrom, Instant coveredTo, String title) {
    return new SignalDigestInput(
        WorkspaceSeedSql.insertWorkspace(entityManager, "ws-" + UUID.randomUUID()),
        UUID.randomUUID(),
        coveredFrom,
        coveredTo,
        List.of(new SignalDigestInput.Signal("risk", title, "description", null)));
  }
}
