package works.momens.server.minsu.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.RestClient;
import works.momens.server.common.api.BusinessException;
import works.momens.server.minsu.MinsuErrorCode;
import works.momens.server.minsu.llm.MinsuJson;

class RetrievalClientTest {
  @ParameterizedTest
  @DisplayName("응답 헤더와 본문 전체에 검색 기한을 적용하고 HTTP 요청 지표를 기록한다")
  @ValueSource(strings = {"headers", "body", "chunks"})
  void timesOutBeforeResponseCompletes(String delayed) throws IOException {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/internal/v1/search",
        exchange -> {
          try (exchange) {
            exchange.getRequestBody().readAllBytes();
            if (delayed.equals("headers")) Thread.sleep(2000);
            exchange.sendResponseHeaders(200, 20);
            if (delayed.equals("body")) Thread.sleep(2000);
            for (int i = 0; i < 20; i++) {
              if (delayed.equals("chunks")) Thread.sleep(100);
              exchange.getResponseBody().write(' ');
              exchange.getResponseBody().flush();
            }
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        });
    server.setExecutor(Thread::startVirtualThread);
    server.start();
    var properties =
        new MinsuQueryProperties(
            URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
            Duration.ofMillis(500),
            false);
    var meters = new SimpleMeterRegistry();
    var observations = ObservationRegistry.create();
    observations
        .observationConfig()
        .observationHandler(DefaultMeterObservationHandler.builder(meters).build());
    var client =
        new RetrievalClient(
            properties, new MinsuJson(), RestClient.builder().observationRegistry(observations));
    try {
      long started = System.nanoTime();
      assertThatExceptionOfType(BusinessException.class)
          .isThrownBy(() -> client.search(UUID.randomUUID(), UUID.randomUUID(), "질문", 1))
          .extracting(BusinessException::getErrorCode)
          .isEqualTo(MinsuErrorCode.MINSU_SEARCH_TIMEOUT);
      assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(1800));
      assertThat(meters.get("http.client.requests").timer().count()).isOne();
    } finally {
      server.stop(0);
      client.close();
    }
  }
}
