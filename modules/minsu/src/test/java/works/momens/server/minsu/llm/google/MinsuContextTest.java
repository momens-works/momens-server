package works.momens.server.minsu.llm.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestClient;
import works.momens.server.memory.ConfirmedMemoryReader;
import works.momens.server.minsu.SignalTaskDraftGenerator;
import works.momens.server.minsu.SignalTaskDraftInput;
import works.momens.server.minsu.TaskDraft;
import works.momens.server.minsu.draft.ledger.TaskDraftGenerationEnroller;
import works.momens.server.minsu.llm.MinsuLlmProperties;
import works.momens.server.minsu.llm.ModelSelection;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskRole;
import works.momens.server.source.SourceRefReader;

class MinsuContextTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class))
          .withBean(RestClient.Builder.class, RestClient::builder)
          .withBean(ConfirmedMemoryReader.class, () -> mock(ConfirmedMemoryReader.class))
          .withBean(SourceRefReader.class, () -> mock(SourceRefReader.class))
          .withUserConfiguration(TestApplication.class);

  @Test
  @DisplayName("유효한 설정으로 기동하고 client 생성이 실패하면 fallback draft를 반환한다")
  void startsWithValidEnabledConfigAndTurnsClientFactoryFailureIntoFallback() {
    contextRunner
        .withPropertyValues(
            "momens.minsu.task-draft.enabled=true",
            "momens.minsu.llm.provider=google",
            "momens.minsu.llm.model=gemini-3.5-flash-lite",
            "momens.minsu.llm.google.project=test-project",
            "momens.minsu.llm.google.location=global")
        .run(context -> {
          assertThat(context).hasNotFailed();
          TaskDraft draft =
              context
                  .getBean(SignalTaskDraftGenerator.class)
                  .prepare(new SignalTaskDraftInput("시그널 제목", "risk", "설명", null, List.of()))
                  .draft();

          assertThat(draft).isEqualTo(new TaskDraft("시그널 제목", TaskRole.PM, TaskPriority.MEDIUM));
          assertThat(context.getBean(FailingGoogleClientFactory.class).calls).hasValue(1);
          assertThat(context.getBean(MinsuLlmProperties.class).timeout())
              .isEqualTo(Duration.ofSeconds(8));
        });
  }

  @ParameterizedTest
  @DisplayName("설정이 유효하지 않아도 기동하고 client를 만들지 않으며 설정 유효 gauge를 0으로 둔다")
  @MethodSource("invalidConfiguration")
  void startsWithInvalidConfigurationAndDoesNotCreateClient(String property, String value) {
    contextRunner
        .withPropertyValues(
            "momens.minsu.task-draft.enabled=true",
            "momens.minsu.llm.provider=google",
            "momens.minsu.llm.model=gemini-3.5-flash-lite",
            "momens.minsu.llm.google.project=test-project",
            "momens.minsu.llm.google.location=global",
            property + "=" + value)
        .run(context -> {
          assertThat(context).hasNotFailed();
          context
              .getBean(SignalTaskDraftGenerator.class)
              .prepare(new SignalTaskDraftInput("시그널 제목", "risk", "설명", null, List.of()))
              .draft();

          assertThat(context.getBean(FailingGoogleClientFactory.class).calls).hasValue(0);
          assertThat(
                  context
                      .getBean(MeterRegistry.class)
                      .get("momens.minsu.llm.config.valid")
                      .tag("use.case", "signal_task_draft")
                      .gauge()
                      .value())
              .isZero();
        });
  }

  private static Stream<Arguments> invalidConfiguration() {
    return Stream.of(
        Arguments.of("momens.minsu.llm.provider", "other"),
        Arguments.of("momens.minsu.llm.model", "other-model"),
        Arguments.of("momens.minsu.llm.timeout", "0s"),
        Arguments.of("momens.minsu.llm.google.location", "asia-northeast3"));
  }

  // 슬라이스 테스트용 부트스트랩(MinsuModuleTestApplication)만 스캔에서 제외한다. 그 클래스가 잡히면
  // @EnableAutoConfiguration이 켜져 DataSource 없이 도는 이 컨텍스트에서 Flyway·JPA 자동 구성이
  // 실패한다. 루트 패키지에 추가되는 빈도 검증하기 위해 스캔 범위를 좁히지 않고 부트스트랩만
  // 제외한다.
  // 부트스트랩이 package-private이라 타입 대신 이름으로 지정한다.
  // 앱 통합 테스트가 명시적으로 import하는 root test fixture도 이 독립 컨텍스트에서는 제외한다.
  // 이 테스트에서는 DataSource를 구성하지 않으므로 영속성 계층에 의존하는 패키지는 제외한다. 이 테스트가 보는 것은 설정 축과 provider 배선이므로 적재기는
  // mock으로 대체한다.
  @Configuration(proxyBeanMethods = false)
  @ComponentScan(
      basePackages = "works.momens.server.minsu",
      excludeFilters =
          @ComponentScan.Filter(
              type = FilterType.REGEX,
              pattern =
                  "works\\.momens\\.server\\.minsu\\.MinsuModuleTestApplication"
                      + "|works\\.momens\\.server\\.minsu\\.MinsuLlmTestFixture.*"
                      + "|works\\.momens\\.server\\.minsu\\.draft\\.ledger\\..*"
                      + "|works\\.momens\\.server\\.minsu\\.digest\\..*"))
  static class TestApplication {

    @Bean
    TaskDraftGenerationEnroller taskDraftGenerationEnroller() {
      return mock(TaskDraftGenerationEnroller.class);
    }

    @Bean
    MeterRegistry meterRegistry() {
      return new SimpleMeterRegistry();
    }

    @Bean
    ObservationRegistry observationRegistry() {
      return ObservationRegistry.create();
    }

    @Bean
    FailingGoogleClientFactory failingGoogleClientFactory() {
      return new FailingGoogleClientFactory();
    }

    @Bean
    @Primary
    GoogleClientFactory testGoogleClientFactory(FailingGoogleClientFactory factory) {
      return factory;
    }
  }

  static final class FailingGoogleClientFactory implements GoogleClientFactory {

    private final AtomicInteger calls = new AtomicInteger();

    @Override
    public GoogleSdkClient create(ModelSelection selection) {
      calls.incrementAndGet();
      throw new IllegalStateException("ADC unavailable");
    }
  }
}
