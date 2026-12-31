package works.momens.server.auth.internal.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.cors.CorsConfigurationSource;
import works.momens.server.auth.internal.config.AuthProperties;
import works.momens.server.user.UserService;

/**
 * 공개 경로에는 resource-server 필터를 적용하지 않습니다. 만료된 Bearer 헤더가 붙은 refresh 요청도 인증 필터가 먼저 거부하지 않아야 합니다.
 *
 * <p>쿠키를 실은 cross-origin 요청을 위해 공개·보호 체인 모두 {@link CorsConfigurationSource}로 CORS를 적용합니다. CSRF 정책은
 * SameSite 쿠키를 전제로 합니다(ADR-0003).
 */
@Configuration
class SecurityConfig {

  private static final String[] PUBLIC_PATHS = {
    "/actuator/health/**",
    "/api/health",
    "/api/auth/google/token",
    "/api/auth/apple/token",
    "/api/auth/apple/notifications",
    "/api/auth/google/login",
    "/api/auth/google/callback",
    "/api/auth/apple/login",
    "/api/auth/apple/callback",
    "/api/auth/refresh",
    "/api/auth/logout",
    "/api/auth/web/refresh",
    "/api/auth/web/logout",
    "/api/source-connections/oauth/callback",
    "/api/mobile/app-update"
  };

  /** 만료된 Bearer 헤더가 공개 요청을 차단하지 않도록 Resource Server 필터를 적용하지 않습니다. */
  @Bean
  @Order(1)
  SecurityFilterChain publicSecurityFilterChain(HttpSecurity http) throws Exception {
    // CorsConfigurationSource 빈(corsConfigurationSource)을 이름으로 찾아 적용합니다.
    http.securityMatcher(PUBLIC_PATHS)
        .cors(Customizer.withDefaults())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(AbstractHttpConfigurer::disable)
        .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
    return http.build();
  }

  @Bean
  @Order(2)
  SecurityFilterChain apiSecurityFilterChain(
      HttpSecurity http,
      JwtDecoder accessTokenDecoder,
      UserService userService,
      SecurityErrorWriter errorWriter,
      BearerTokenResolver bearerTokenResolver,
      AuthenticationEntryPoint authenticationEntryPoint,
      AccessDeniedHandler accessDeniedHandler)
      throws Exception {
    http.cors(Customizer.withDefaults())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // 무상태 Bearer/쿠키 API. same-domain 배포라 CSRF는 SameSite 쿠키 속성으로 막습니다(ADR-0003).
        .csrf(AbstractHttpConfigurer::disable)
        .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
        .oauth2ResourceServer(oauth2 ->
            oauth2
                .authenticationEntryPoint(authenticationEntryPoint)
                .accessDeniedHandler(accessDeniedHandler)
                .bearerTokenResolver(bearerTokenResolver)
                .jwt(jwt -> jwt.decoder(accessTokenDecoder)))
        // 빈으로 등록하면 서블릿 필터로도 등록되어 공개 경로까지 적용되므로 이 체인에서만 생성합니다.
        .addFilterAfter(
            new DeletedAccountFilter(userService, errorWriter),
            BearerTokenAuthenticationFilter.class)
        .exceptionHandling(ex ->
            ex.authenticationEntryPoint(authenticationEntryPoint)
                .accessDeniedHandler(accessDeniedHandler));
    return http.build();
  }

  /**
   * Bearer 토큰 추출. 모바일은 Authorization 헤더, 웹은 access HttpOnly 쿠키로 보냅니다. 헤더를 먼저 보고 없으면 access 쿠키에서
   * 읽습니다. 쿠키 이름은 설정({@code momens.auth.web.cookie.access-name})을 따릅니다.
   */
  @Bean
  BearerTokenResolver bearerTokenResolver(AuthProperties properties) {
    String accessCookieName = properties.web().cookie().accessName();
    DefaultBearerTokenResolver headerResolver = new DefaultBearerTokenResolver();
    return request -> {
      String fromHeader = headerResolver.resolve(request);
      if (fromHeader != null) {
        return fromHeader;
      }
      return cookieValue(request, accessCookieName);
    };
  }

  private static String cookieValue(HttpServletRequest request, String name) {
    if (request.getCookies() == null) {
      return null;
    }
    for (Cookie cookie : request.getCookies()) {
      if (name.equals(cookie.getName())) {
        return cookie.getValue();
      }
    }
    return null;
  }
}
