package works.momens.server.support.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationPredicate;
import io.micrometer.tracing.exporter.FinishedSpan;
import io.micrometer.tracing.exporter.SpanExportingPredicate;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class HealthTracingExclusionConfigTest {

  private final HealthTracingExclusionConfig config = new HealthTracingExclusionConfig();
  private final ObservationPredicate observationPredicate =
      config.healthRequestChildObservationPredicate();
  private final SpanExportingPredicate spanExportingPredicate =
      config.healthRequestSpanExportingPredicate();

  @ParameterizedTest
  @ValueSource(strings = {"/api/health", "/actuator/health", "/actuator/health/liveness"})
  @DisplayName("health 경로의 요청 span은 export하지 않는다")
  void dropsHealthRequestSpan(String path) {
    assertThat(spanExportingPredicate.isExportable(spanWithUrl(path))).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/api/v1/workspaces", "/api/healthz", "/actuator/healthz"})
  @DisplayName("health 경로가 아닌 요청 span은 export한다")
  void keepsOtherRequestSpan(String path) {
    assertThat(spanExportingPredicate.isExportable(spanWithUrl(path))).isTrue();
  }

  @Test
  @DisplayName("http.url이 없는 span은 export한다")
  void keepsSpanWithoutUrl() {
    FinishedSpan span = mock(FinishedSpan.class);
    given(span.getTags()).willReturn(Map.of());

    assertThat(spanExportingPredicate.isExportable(span)).isTrue();
  }

  @Test
  @DisplayName("health 요청 observation은 켜 두어 http.server.requests 지표를 남긴다")
  void keepsHealthRequestObservation() {
    bindRequest("/api/health");

    assertThat(observationPredicate.test("http.server.requests", serverContext("/api/health")))
        .isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/api/health", "/actuator/health/liveness"})
  @DisplayName("health 요청을 처리하는 동안 생기는 observation은 끈다")
  void disablesObservationDuringHealthRequest(String path) {
    bindRequest(path);

    assertThat(
            observationPredicate.test("spring.security.authorizations", new Observation.Context()))
        .isFalse();
  }

  @Test
  @DisplayName("health가 아닌 요청을 처리하는 동안 생기는 observation은 부모가 꺼져 있어도 켠다")
  void keepsObservationDuringOtherRequestUnderNoopParent() {
    bindRequest("/api/v1/workspaces");
    Observation.Context context = new Observation.Context();
    context.setParentObservation(Observation.NOOP);

    assertThat(observationPredicate.test("spring.security.authorizations", context)).isTrue();
  }

  @Test
  @DisplayName("요청 밖에서 시작한 observation은 켠다")
  void keepsObservationOutsideRequest() {
    assertThat(observationPredicate.test("tasks.scheduled.execution", new Observation.Context()))
        .isTrue();
  }

  @AfterEach
  void resetRequest() {
    RequestContextHolder.resetRequestAttributes();
  }

  private static void bindRequest(String path) {
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(new MockHttpServletRequest("GET", path)));
  }

  private static FinishedSpan spanWithUrl(String url) {
    FinishedSpan span = mock(FinishedSpan.class);
    given(span.getTags()).willReturn(Map.of("http.url", url));
    return span;
  }

  private static ServerRequestObservationContext serverContext(String path) {
    return new ServerRequestObservationContext(
        new MockHttpServletRequest("GET", path), new MockHttpServletResponse());
  }
}
