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
 * 운영과 같은 구성에 자동 구성된 {@link RestClient.Builder}가 있고, 그 Builder로 만든 클라이언트의 호출이 observation으로 기록되는지
 * 확인한다.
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
