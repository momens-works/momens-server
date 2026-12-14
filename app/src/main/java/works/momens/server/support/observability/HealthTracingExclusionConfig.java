package works.momens.server.support.observability;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationPredicate;
import io.micrometer.tracing.exporter.SpanExportingPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;

/**
 * health 점검 요청(k8s probe의 {@code /actuator/health/**}, 바깥 가동 점검의 {@code /api/health})을 trace에서 뺍니다.
 *
 * <p>요청 observation 자체를 끄면 {@code http.server.requests} 지표까지 사라지므로 둘로 나눕니다. 요청 아래에서 생기는 자식
 * observation은 끄고, 요청 span은 export 단계에서 뺍니다. 요청 span만 빼면 자식 span이 부모 없이 export됩니다.
 */
@Configuration
public class HealthTracingExclusionConfig {

  @Bean
  ObservationPredicate healthRequestChildObservationPredicate() {
    return (name, context) -> {
      Observation.ContextView root = rootOf(context);
      if (root == context
          || !(root instanceof ServerRequestObservationContext serverContext)
          || serverContext.getCarrier() == null) {
        return true;
      }
      return !isHealthPath(serverContext.getCarrier().getRequestURI());
    };
  }

  @Bean
  SpanExportingPredicate healthRequestSpanExportingPredicate() {
    // 서버 span의 http.url은 쿼리를 뺀 경로입니다.
    return span -> !isHealthPath(span.getTags().get("http.url"));
  }

  private static Observation.ContextView rootOf(Observation.ContextView context) {
    Observation.ContextView current = context;
    while (current.getParentObservation() != null) {
      current = current.getParentObservation().getContextView();
    }
    return current;
  }

  private static boolean isHealthPath(String path) {
    return path != null
        && (path.equals("/api/health")
            || path.equals("/actuator/health")
            || path.startsWith("/actuator/health/"));
  }
}
