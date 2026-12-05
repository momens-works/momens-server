package works.momens.server.mcp.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class McpWebPropertiesTest {
  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(McpWebConfiguration.class)
          .withPropertyValues("spring.profiles.active=local");

  @ParameterizedTest
  @DisplayName("https origin과 loopback http origin을 web-base-uri로 허용한다")
  @ValueSource(
      strings = {
        "https://app.example.com",
        "https://app.example.com:65535",
        "https://dev.example.com/",
        "http://localhost:5173",
        "http://127.0.0.1:3000",
        "http://[::1]:5173"
      })
  void acceptsWebOrigins(String uri) {
    runner
        .withPropertyValues("momens.mcp.web-base-uri=" + uri)
        .run(context -> assertThat(context).hasNotFailed());
  }

  @ParameterizedTest
  @DisplayName("origin 형식이 아니거나 포트가 잘못된 web-base-uri는 컨텍스트 시작에 실패한다")
  @ValueSource(
      strings = {
        "",
        "/relative",
        "http://app.example.com",
        "https://user@app.example.com",
        "https://app.example.com/path",
        "https://app.example.com?task=other",
        "https://app.example.com#fragment",
        "ftp://app.example.com",
        "https://app.example.com:65536",
        "http://localhost:65536",
        "https://app.example.com:0"
      })
  void rejectsInvalidOrigins(String uri) {
    runner
        .withPropertyValues("momens.mcp.web-base-uri=" + uri)
        .run(context -> assertThat(context).hasFailed());
  }

  @Test
  @DisplayName("web-base-uri가 없으면 컨텍스트 시작에 실패한다")
  void requiresExplicitOrigin() {
    runner.run(context -> assertThat(context).hasFailed());
  }

  @ParameterizedTest
  @DisplayName("dev·prod profile이 활성이거나 profile이 없으면 http web-base-uri로 컨텍스트 시작에 실패한다")
  @ValueSource(strings = {"dev", "prod", "local,prod", "test,dev", ""})
  void rejectsHttpOutsideLocalTest(String profiles) {
    runner
        .withPropertyValues(
            "spring.profiles.active=" + profiles, "momens.mcp.web-base-uri=http://localhost:5173")
        .run(context -> assertThat(context).hasFailed());
  }

  @ParameterizedTest
  @DisplayName("local·test profile에서는 http loopback web-base-uri를 허용한다")
  @ValueSource(strings = {"local", "test"})
  void acceptsLoopbackForLocalTest(String profile) {
    runner
        .withPropertyValues(
            "spring.profiles.active=" + profile, "momens.mcp.web-base-uri=http://localhost:5173")
        .run(context -> assertThat(context).hasNotFailed());
  }

  @ParameterizedTest
  @DisplayName("dev·prod profile이나 profile이 없을 때 https web-base-uri를 허용한다")
  @ValueSource(strings = {"dev", "prod", ""})
  void acceptsHttpsForDeployment(String profile) {
    runner
        .withPropertyValues(
            "spring.profiles.active=" + profile, "momens.mcp.web-base-uri=https://app.example.com")
        .run(context -> assertThat(context).hasNotFailed());
  }
}
