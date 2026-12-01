package works.momens.server.auth.internal.google;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

class GoogleOAuthConfigTest {

  @Test
  @DisplayName("Google OAuth RestClient는 컨텍스트의 RestClient.Builder로 만들어진다")
  void buildsClientFromContextRestClientBuilder() {
    AtomicInteger requestedBuilders = new AtomicInteger();
    new ApplicationContextRunner()
        .withUserConfiguration(GoogleOAuthConfig.class)
        .withBean(
            RestClient.Builder.class,
            () -> {
              requestedBuilders.incrementAndGet();
              return RestClient.builder();
            },
            definition -> definition.setScope(BeanDefinition.SCOPE_PROTOTYPE))
        .run(context -> {
          assertThat(context).hasNotFailed().hasSingleBean(RestClient.class);
          assertThat(requestedBuilders).hasValue(1);
        });
  }
}
