package works.momens.server.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.search.Search;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;

/**
 * 관측 데이터에서 걷어내는 것과 남기는 것(MOM-1277).
 *
 * <p>health 요청은 trace에서 빠지지만 {@code http.server.requests} 지표는 남고, 그 아래의 Spring Security
 * observation은 꺼져 인가 지표에 잡히지 않습니다. Spring Security 필터 체인 observation은 꺼져 필터별 지표 이름이 생기지 않습니다. span
 * export는 test 프로필에서 꺼져 있어 {@code HealthTracingExclusionConfigTest}가 확인합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ObservationNoiseIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private MeterRegistry meterRegistry;

  @Test
  @DisplayName("health 요청은 요청 지표에 남고 인가 지표에는 잡히지 않는다")
  void healthRequestKeepsRequestMetricOnly() throws Exception {
    long authorizationsBefore = authorizationCount();

    mockMvc.perform(get("/api/health"));
    mockMvc.perform(get("/actuator/health/liveness"));

    assertThat(meterRegistry.find("http.server.requests").tag("uri", "/api/health").timer())
        .isNotNull();
    assertThat(meterRegistry.find("http.server.requests").tag("uri", "/actuator/health/**").timer())
        .isNotNull();
    assertThat(authorizationCount()).isEqualTo(authorizationsBefore);
  }

  @Test
  @DisplayName("health가 아닌 요청은 인가 지표에 잡힌다")
  void otherRequestIsRecordedInAuthorizationMetric() throws Exception {
    long authorizationsBefore = authorizationCount();

    mockMvc.perform(get("/api/v1/workspaces").header("API-Version", "1"));

    assertThat(authorizationCount()).isGreaterThan(authorizationsBefore);
  }

  @Test
  @DisplayName("Spring Security 필터 체인 지표는 만들어지지 않는다")
  void securityFilterChainMetricsAreNotRecorded() throws Exception {
    mockMvc.perform(get("/api/v1/workspaces").header("API-Version", "1"));

    assertThat(meterRegistry.getMeters())
        .noneMatch(meter -> meter.getId().getName().startsWith("spring.security.filterchains"));
  }

  private long authorizationCount() {
    return Search.in(meterRegistry).name("spring.security.authorizations").timers().stream()
        .mapToLong(timer -> timer.count())
        .sum();
  }
}
