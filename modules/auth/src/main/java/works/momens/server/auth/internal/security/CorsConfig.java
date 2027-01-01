package works.momens.server.auth.internal.security;

import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import works.momens.server.auth.internal.config.CorsProperties;

/**
 * CORS 정책 빈. {@link SecurityConfig}의 두 체인이 이 {@link CorsConfigurationSource}를 {@code .cors()}에 물려
 * 씁니다.
 *
 * <p>허용 origin을 명시 등록하고 credentials를 허용해, 웹이 HttpOnly 쿠키를 실은 cross-origin 요청을 보낼 수 있게 합니다. CORS 규격상
 * credentials를 허용하는 경로에서는 와일드카드 Origin을 사용할 수 없습니다.
 *
 * <p>Apple 인증 결과는 cross-site POST 요청으로 전달되며, {@code Origin}이 모먼스 웹의 Origin과 다르거나 {@code null}일 수
 * 있습니다. 따라서 Apple 인증 결과를 수신하는 경로에 한해 모든 Origin을 허용하되 CORS credentials는 허용하지 않습니다. 인증 결과의 유효성은
 * Origin에 의존하지 않고 state와 nonce를 검증하여 판단합니다.
 */
@Configuration
@EnableConfigurationProperties(CorsProperties.class)
class CorsConfig {

  @Bean
  CorsConfigurationSource corsConfigurationSource(CorsProperties properties) {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(properties.allowedOrigins());
    config.setAllowedMethods(properties.allowedMethods());
    config.setAllowedHeaders(properties.allowedHeaders());
    config.setAllowCredentials(properties.allowCredentials());
    config.setMaxAge(properties.maxAge());

    CorsConfiguration appleCallback = new CorsConfiguration();
    appleCallback.setAllowedOrigins(List.of(CorsConfiguration.ALL));
    appleCallback.setAllowedMethods(List.of(HttpMethod.POST.name()));

    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/auth/apple/callback", appleCallback);
    source.registerCorsConfiguration("/**", config);
    return source;
  }
}
