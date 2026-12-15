package works.momens.server.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.search.Search;
import io.micrometer.tracing.exporter.FinishedSpan;
import io.micrometer.tracing.exporter.SpanExportingPredicate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;

/** span export는 test 프로필에서 꺼져 있어 health 요청 span을 빼는 조건은 bean으로 등록되었는지만 확인합니다. */
@SpringBootTest
@AutoConfigureMockMvc
class ObservationNoiseIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private MeterRegistry meterRegistry;
  @Autowired private List<SpanExportingPredicate> spanExportingPredicates;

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

  @Test
  @DisplayName("health 요청 span을 빼는 export 조건이 bean으로 등록된다")
  void healthSpanExportingPredicateIsRegistered() {
    FinishedSpan span = mock(FinishedSpan.class);
    given(span.getTags()).willReturn(Map.of("http.url", "/api/health"));

    assertThat(spanExportingPredicates).anyMatch(predicate -> !predicate.isExportable(span));
  }

  private long authorizationCount() {
    return Search.in(meterRegistry).name("spring.security.authorizations").timers().stream()
        .mapToLong(timer -> timer.count())
        .sum();
  }
}
