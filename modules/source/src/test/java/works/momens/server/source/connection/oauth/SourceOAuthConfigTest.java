package works.momens.server.source.connection.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

class SourceOAuthConfigTest {

  @Test
  @DisplayName("provider 클라이언트 세 개는 컨텍스트의 RestClient.Builder로 만들어진다")
  void buildsClientsFromContextRestClientBuilder() {
    AtomicInteger requestedBuilders = new AtomicInteger();
    new ApplicationContextRunner()
        .withUserConfiguration(SourceOAuthConfig.class)
        .withBean(
            RestClient.Builder.class,
            () -> {
              requestedBuilders.incrementAndGet();
              return RestClient.builder();
            },
            definition -> definition.setScope(BeanDefinition.SCOPE_PROTOTYPE))
        .withPropertyValues(
            "momens.source.oauth.state-ttl=10m",
            "momens.source.oauth.providers.figma.client-id=",
            "momens.source.figma.token-refresh.interval=1h",
            "momens.source.figma.token-refresh.window=1d")
        .run(context -> {
          assertThat(context)
              .hasNotFailed()
              .hasSingleBean(ProviderOAuthClient.class)
              .hasSingleBean(FigmaWebhookClient.class)
              .hasSingleBean(FigmaTokenRefreshClient.class);
          assertThat(requestedBuilders).hasValue(3);
        });
  }
}
