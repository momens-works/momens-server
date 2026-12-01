package works.momens.server.observability;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;

/**
 * 외부 HTTP 호출의 observation 배선 검증.
 *
 * <p>외부 클라이언트 설정은 컨텍스트에 {@link RestClient.Builder}가 없으면 기본 builder로 폴백하므로, 자동 구성 의존성이 빠져도 기동은 된다. 이
 * 테스트는 운영과 같은 구성에 그 빈이 있고, 그 빈으로 만든 클라이언트의 호출이 observation으로 기록되는지 확인한다.
 *
 * <p>외부 서비스로 trace 헤더가 전파되는지는 확인하지 않는다. Boot는 {@code management.tracing.export.enabled}가 꺼져 있으면 전파
 * 구성도 등록하지 않는다.
 */
@SpringBootTest
class RestClientObservationTest extends AbstractPostgresIntegrationTest {

  private static final String CLIENT_NAME = "restclient-observation.test";

  @Autowired private RestClient.Builder restClientBuilder;
  @Autowired private MeterRegistry meterRegistry;

  @Test
  @DisplayName("자동 구성된 RestClient.Builder로 만든 클라이언트의 호출은 http.client.requests 지표로 기록된다")
  void recordsClientRequestObservation() {
    RestClient client =
        restClientBuilder
            .requestInterceptor((request, body, execution) ->
                new MockClientHttpResponse(new byte[0], HttpStatus.OK))
            .build();

    client.get().uri("http://" + CLIENT_NAME + "/ping").retrieve().toBodilessEntity();

    assertThat(meterRegistry.find("http.client.requests").tag("client.name", CLIENT_NAME).timer())
        .isNotNull()
        .satisfies(timer -> assertThat(timer.count()).isEqualTo(1));
  }
}
