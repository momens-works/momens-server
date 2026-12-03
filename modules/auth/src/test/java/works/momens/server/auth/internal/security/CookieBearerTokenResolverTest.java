package works.momens.server.auth.internal.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import works.momens.server.auth.internal.config.AuthProperties;

/** 보호 API의 Bearer 토큰 추출: 모바일 헤더 + 웹 access 쿠키. */
class CookieBearerTokenResolverTest {

  private final BearerTokenResolver resolver =
      new SecurityConfig().bearerTokenResolver(properties());

  @Test
  @DisplayName("Authorization 헤더가 없으면 access_token 쿠키에서 토큰을 읽는다")
  void resolvesFromAccessCookieWhenNoAuthorizationHeader() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setCookies(new Cookie("access_token", "cookie-jwt"));

    assertThat(resolver.resolve(request)).isEqualTo("cookie-jwt");
  }

  @Test
  @DisplayName("Authorization 헤더가 access_token 쿠키보다 우선한다")
  void prefersAuthorizationHeaderOverAccessCookie() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("Authorization", "Bearer header-jwt");
    request.setCookies(new Cookie("access_token", "cookie-jwt"));

    assertThat(resolver.resolve(request)).isEqualTo("header-jwt");
  }

  @Test
  @DisplayName("헤더도 쿠키도 없으면 null을 반환한다")
  void returnsNullWhenNeitherHeaderNorCookiePresent() {
    assertThat(resolver.resolve(new MockHttpServletRequest())).isNull();
  }

  @Test
  @DisplayName("access_token 쿠키가 아닌 쿠키에서는 토큰을 읽지 않는다")
  void ignoresCookiesOtherThanAccessCookie() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setCookies(new Cookie("session_token", "other-jwt"));

    assertThat(resolver.resolve(request)).isNull();
  }

  private static AuthProperties properties() {
    return new AuthProperties(
        "unit-test-momens-auth-jwt-secret-0123456789abcdef",
        Duration.ofMinutes(15),
        Duration.ofDays(14),
        new AuthProperties.Google(List.of("aud"), "https://www.googleapis.com/oauth2/v3/certs"),
        new AuthProperties.Web(
            null,
            new AuthProperties.Web.Cookie(true, "Lax", "access_token", "refresh_token", null),
            null));
  }
}
