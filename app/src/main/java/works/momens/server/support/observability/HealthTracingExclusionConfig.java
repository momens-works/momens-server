package works.momens.server.support.observability;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationPredicate;
import io.micrometer.observation.ObservationView;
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
      Observation.ContextView current = context;
      ObservationView parent;
      while ((parent = current.getParentObservation()) != null) {
        // 꺼진 자식의 scope 안에서 만든 observation은 부모가 noop으로 보여 요청 경로를 알 수 없습니다.
        // 이 경우를 켜 두면 부모 없는 span이 export되므로 함께 끕니다.
        if (parent instanceof Observation observation && observation.isNoop()) {
          return false;
        }
        current = parent.getContextView();
      }
      if (current == context
          || !(current instanceof ServerRequestObservationContext serverContext)) {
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

  private static boolean isHealthPath(String path) {
    return path != null
        && (path.equals("/api/health")
            || path.equals("/actuator/health")
            || path.startsWith("/actuator/health/"));
  }
}
