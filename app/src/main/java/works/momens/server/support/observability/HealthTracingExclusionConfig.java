package works.momens.server.support.observability;

import io.micrometer.observation.ObservationPredicate;
import io.micrometer.tracing.exporter.SpanExportingPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * health 점검 요청(k8s probe의 {@code /actuator/health/**}, 바깥 가동 점검의 {@code /api/health})을 trace에서 뺍니다.
 *
 * <p>요청 observation 자체를 끄면 {@code http.server.requests} 지표까지 사라지므로 둘로 나눕니다. 요청을 처리하는 동안 생기는
 * observation은 끄고, 요청 span은 export 단계에서 뺍니다. 요청 span만 빼면 그 아래 span이 부모 없이 export됩니다.
 */
@Configuration
public class HealthTracingExclusionConfig {

  @Bean
  ObservationPredicate healthRequestChildObservationPredicate() {
    // 요청 observation은 RequestContextFilter보다 먼저 시작해 요청 정보가 없으므로 context로 구분해 켜 둡니다.
    // 그 아래 observation은 꺼진 부모의 scope 안에서 생기면 부모로 요청 경로를 알 수 없어, 지금 스레드의 요청으로 판단합니다.
    return (name, context) ->
        context instanceof ServerRequestObservationContext
            || !(RequestContextHolder.getRequestAttributes()
                    instanceof ServletRequestAttributes attributes
                && isHealthPath(attributes.getRequest().getRequestURI()));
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
