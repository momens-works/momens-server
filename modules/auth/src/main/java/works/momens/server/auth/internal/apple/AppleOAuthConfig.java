package works.momens.server.auth.internal.apple;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import works.momens.server.auth.internal.config.AppleProperties;

@Configuration
@EnableConfigurationProperties(AppleProperties.class)
class AppleOAuthConfig {

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
  private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

  @Bean
  AppleOAuthClient appleOAuthClient(
      RestClient.Builder restClientBuilder, AppleProperties properties) {
    JdkClientHttpRequestFactory requestFactory =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
    requestFactory.setReadTimeout(READ_TIMEOUT);
    return new AppleOAuthClient(
        restClientBuilder.requestFactory(requestFactory).build(), properties);
  }
}
