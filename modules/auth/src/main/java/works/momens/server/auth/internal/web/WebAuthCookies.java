package works.momens.server.auth.internal.web;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import works.momens.server.auth.internal.config.AuthProperties;

/**
 * 웹 인증 쿠키 빌더.
 *
 * <p>access는 모든 보호 API로 보내야 해 {@code Path=/}, refresh는 인증 엔드포인트로만 좁혀 {@code Path=/api/auth}로 둡니다.
 * 핸드셰이크용 state/PKCE-verifier는 콜백 경로로만 가는 단명 쿠키이고 콜백에서 즉시 만료합니다. same-domain 배포라 CSRF는 SameSite로
 * 충족합니다(MOM-22, ADR-0003).
 *
 * <p>Apple은 인증 결과를 cross-site POST 요청으로 전달하므로, 인증 과정에서 필요한 state와 nonce 쿠키에만 {@code SameSite=None;
 * Secure}를 적용합니다. 인증 요청과 응답의 일치 여부를 검증하여 위조된 인증 요청과 토큰의 재사용을 방지합니다.
 */
@Component
@RequiredArgsConstructor
public class WebAuthCookies {

  private static final String STATE_COOKIE = "oauth_state";
  private static final String PKCE_VERIFIER_COOKIE = "oauth_pkce_verifier";
  private static final String NONCE_COOKIE = "oauth_nonce";

  private static final Duration HANDSHAKE_TTL = Duration.ofMinutes(10);
  private static final String ACCESS_PATH = "/";
  private static final String REFRESH_PATH = "/api/auth";
  // handshake 쿠키는 콜백에서만 읽으므로 경로를 콜백으로 좁혀 다른 인증 엔드포인트로 전송되지 않게 합니다.
  private static final String GOOGLE_CALLBACK_PATH = "/api/auth/google/callback";
  private static final String APPLE_CALLBACK_PATH = "/api/auth/apple/callback";

  private final AuthProperties properties;

  public ResponseCookie accessToken(String value) {
    return base(cookie().accessName(), value, ACCESS_PATH, properties.accessTtl()).build();
  }

  public ResponseCookie refreshToken(String value) {
    return base(cookie().refreshName(), value, REFRESH_PATH, properties.refreshTtl()).build();
  }

  public ResponseCookie clearAccessToken() {
    return base(cookie().accessName(), "", ACCESS_PATH, Duration.ZERO).build();
  }

  public ResponseCookie clearRefreshToken() {
    return base(cookie().refreshName(), "", REFRESH_PATH, Duration.ZERO).build();
  }

  public Optional<String> readRefreshToken(HttpServletRequest request) {
    return read(request, cookie().refreshName());
  }

  public Optional<String> readState(HttpServletRequest request) {
    return read(request, STATE_COOKIE);
  }

  public Optional<String> readPkceVerifier(HttpServletRequest request) {
    return read(request, PKCE_VERIFIER_COOKIE);
  }

  public Optional<String> readNonce(HttpServletRequest request) {
    return read(request, NONCE_COOKIE);
  }

  private static Optional<String> read(HttpServletRequest request, String name) {
    if (request.getCookies() == null) {
      return Optional.empty();
    }
    for (Cookie cookie : request.getCookies()) {
      if (name.equals(cookie.getName())) {
        return Optional.of(cookie.getValue());
      }
    }
    return Optional.empty();
  }

  public ResponseCookie googleState(String value) {
    return googleHandshake(STATE_COOKIE, value, HANDSHAKE_TTL).build();
  }

  public ResponseCookie pkceVerifier(String value) {
    return googleHandshake(PKCE_VERIFIER_COOKIE, value, HANDSHAKE_TTL).build();
  }

  public ResponseCookie clearGoogleState() {
    return googleHandshake(STATE_COOKIE, "", Duration.ZERO).build();
  }

  public ResponseCookie clearPkceVerifier() {
    return googleHandshake(PKCE_VERIFIER_COOKIE, "", Duration.ZERO).build();
  }

  public ResponseCookie appleState(String value) {
    return appleHandshake(STATE_COOKIE, value, HANDSHAKE_TTL).build();
  }

  public ResponseCookie nonce(String value) {
    return appleHandshake(NONCE_COOKIE, value, HANDSHAKE_TTL).build();
  }

  public ResponseCookie clearAppleState() {
    return appleHandshake(STATE_COOKIE, "", Duration.ZERO).build();
  }

  public ResponseCookie clearNonce() {
    return appleHandshake(NONCE_COOKIE, "", Duration.ZERO).build();
  }

  private ResponseCookie.ResponseCookieBuilder base(
      String name, String value, String path, Duration maxAge) {
    AuthProperties.Web.Cookie cfg = cookie();
    ResponseCookie.ResponseCookieBuilder builder =
        ResponseCookie.from(name, value)
            .httpOnly(true)
            .secure(cfg.secure())
            .sameSite(cfg.sameSite())
            .path(path)
            .maxAge(maxAge);
    if (cfg.domain() != null && !cfg.domain().isBlank()) {
      builder.domain(cfg.domain());
    }
    return builder;
  }

  private ResponseCookie.ResponseCookieBuilder googleHandshake(
      String name, String value, Duration maxAge) {
    return base(name, value, GOOGLE_CALLBACK_PATH, maxAge).sameSite("Lax");
  }

  private ResponseCookie.ResponseCookieBuilder appleHandshake(
      String name, String value, Duration maxAge) {
    return base(name, value, APPLE_CALLBACK_PATH, maxAge).sameSite("None").secure(true);
  }

  private AuthProperties.Web.Cookie cookie() {
    return properties.web().cookie();
  }
}
