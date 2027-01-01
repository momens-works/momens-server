package works.momens.server.auth.internal.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.WebAuthCookieUpdate;
import works.momens.server.auth.WebAuthRedirect;
import works.momens.server.auth.WebAuthRefreshFailedException;
import works.momens.server.auth.WebAuthSession;
import works.momens.server.auth.internal.application.WebAuthService;
import works.momens.server.auth.internal.config.AuthProperties;
import works.momens.server.auth.internal.jwt.TokenPair;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.ErrorCode;
import works.momens.server.user.IdentityProvider;

/**
 * 웹 인증의 전송 계층. {@link WebAuthService}의 use case 결과를 쿠키 헤더와 리다이렉트 대상으로 완성합니다.
 *
 * <p>이 클래스가 auth에 있는 이유는 쿠키 속성·success/failure URI·실패 코드 매핑이 모두 auth의 정책이기 때문입니다. 표면 모듈은 결과를 응답에
 * 옮기기만 합니다(MOM-0852).
 */
@Slf4j
@Component
@RequiredArgsConstructor
class WebAuthSessionImpl implements WebAuthSession {

  private static final String SELECT_ACCOUNT_PROMPT = "select_account";
  private static final String APPLE_USER_CANCELLED = "user_cancelled_authorize";

  private final WebAuthService webAuthService;
  private final WebAuthCookies cookies;
  private final AuthProperties properties;

  @Override
  public WebAuthRedirect startGoogleLogin(String prompt) {
    try {
      WebAuthService.GoogleLoginRedirect redirect =
          webAuthService.startGoogleLogin(SELECT_ACCOUNT_PROMPT.equals(prompt));
      return new WebAuthRedirect(
          List.of(
              cookies.googleState(redirect.state()).toString(),
              cookies.pkceVerifier(redirect.codeVerifier()).toString()),
          redirect.authorizationUrl());
    } catch (RuntimeException e) {
      // 콜백과 동일하게 브라우저에는 기본 에러 대신 failure-uri로 보냅니다.
      log.error("web oauth login start failed", e);
      return new WebAuthRedirect(List.of(), failureUri("server_error"));
    }
  }

  @Override
  public WebAuthRedirect completeGoogleLogin(
      HttpServletRequest request, String code, String state) {
    // 핸드셰이크 쿠키는 결과와 무관하게 정리합니다.
    List<String> handshakeCleanup =
        List.of(cookies.clearGoogleState().toString(), cookies.clearPkceVerifier().toString());
    try {
      TokenPair tokens =
          webAuthService.completeGoogleLogin(
              code,
              state,
              cookies.readState(request).orElse(null),
              cookies.readPkceVerifier(request).orElse(null));
      return loginSucceeded(handshakeCleanup, tokens);
    } catch (RuntimeException e) {
      return loginFailed(IdentityProvider.GOOGLE, handshakeCleanup, e);
    }
  }

  @Override
  public WebAuthRedirect startAppleLogin() {
    try {
      WebAuthService.AppleLoginRedirect redirect = webAuthService.startAppleLogin();
      return new WebAuthRedirect(
          List.of(
              cookies.appleState(redirect.state()).toString(),
              cookies.nonce(redirect.nonce()).toString()),
          redirect.authorizationUrl());
    } catch (RuntimeException e) {
      return loginFailed(IdentityProvider.APPLE, List.of(), e);
    }
  }

  @Override
  public WebAuthRedirect completeAppleLogin(
      HttpServletRequest request, String code, String state, String user, String error) {
    List<String> handshakeCleanup =
        List.of(cookies.clearAppleState().toString(), cookies.clearNonce().toString());
    if (APPLE_USER_CANCELLED.equals(error)) {
      return new WebAuthRedirect(handshakeCleanup, failureUri("access_denied"));
    }
    try {
      TokenPair tokens =
          webAuthService.completeAppleLogin(
              code,
              state,
              cookies.readState(request).orElse(null),
              cookies.readNonce(request).orElse(null),
              user);
      return loginSucceeded(handshakeCleanup, tokens);
    } catch (RuntimeException e) {
      return loginFailed(IdentityProvider.APPLE, handshakeCleanup, e);
    }
  }

  private WebAuthRedirect loginSucceeded(List<String> handshakeCleanup, TokenPair tokens) {
    List<String> setCookies = new ArrayList<>(handshakeCleanup);
    setCookies.add(cookies.accessToken(tokens.accessToken()).toString());
    setCookies.add(cookies.refreshToken(tokens.refreshToken()).toString());
    return new WebAuthRedirect(setCookies, properties.web().redirect().successUri());
  }

  private WebAuthRedirect loginFailed(
      IdentityProvider provider, List<String> handshakeCleanup, RuntimeException e) {
    if (e instanceof BusinessException failure) {
      log.warn(
          "web login failed: provider={} code={}", provider.value(), failure.getErrorCode().code());
      return new WebAuthRedirect(
          handshakeCleanup, failureUri(failureError(failure.getErrorCode())));
    }
    // 외부 호출·발급 중 예기치 못한 예외도 브라우저에 JSON을 노출하지 않고 failure-uri로 보냅니다.
    log.error("web login failed unexpectedly: provider={}", provider.value(), e);
    return new WebAuthRedirect(handshakeCleanup, failureUri("server_error"));
  }

  @Override
  public WebAuthCookieUpdate refresh(HttpServletRequest request) {
    Optional<String> refreshToken = cookies.readRefreshToken(request);
    TokenPair tokens;
    try {
      tokens = webAuthService.refresh(refreshToken.orElse(null));
    } catch (BusinessException e) {
      // 쿠키 없이 온 실패는 지울 것이 없고, 늦게 도착하면 다른 탭에서 새로 로그인한 쿠키를 지울 수 있어 그대로 던집니다.
      if (refreshToken.isPresent()
          && (e.getErrorCode() == AuthErrorCode.AUTH_REFRESH_TOKEN_INVALID
              || e.getErrorCode() == CommonErrorCode.AUTH_ACCOUNT_DELETED)) {
        throw new WebAuthRefreshFailedException(e, clearSessionCookies());
      }
      throw e;
    }
    return new WebAuthCookieUpdate(
        List.of(
            cookies.accessToken(tokens.accessToken()).toString(),
            cookies.refreshToken(tokens.refreshToken()).toString()));
  }

  @Override
  public WebAuthCookieUpdate logout(HttpServletRequest request) {
    cookies
        .readRefreshToken(request)
        .ifPresent(refreshToken -> {
          try {
            webAuthService.logout(refreshToken);
          } catch (BusinessException e) {
            // 이미 무효·폐기된 refresh라도 로그아웃은 쿠키를 정리하고 성공으로 끝냅니다(멱등).
            log.debug("web logout with inactive refresh: code={}", e.getErrorCode().code());
          }
        });
    return clearSessionCookies();
  }

  private WebAuthCookieUpdate clearSessionCookies() {
    return new WebAuthCookieUpdate(
        List.of(cookies.clearAccessToken().toString(), cookies.clearRefreshToken().toString()));
  }

  private String failureUri(String error) {
    return UriComponentsBuilder.fromUriString(properties.web().redirect().failureUri())
        .queryParam("error", error)
        .build()
        .encode()
        .toUriString();
  }

  private static String failureError(ErrorCode errorCode) {
    return switch (errorCode.code()) {
      case "AUTH_OAUTH_STATE_INVALID" -> "invalid_state";
      case "AUTH_GOOGLE_EMAIL_NOT_VERIFIED", "AUTH_APPLE_EMAIL_NOT_VERIFIED" ->
          "email_not_verified";
      case "AUTH_OAUTH_EXCHANGE_FAILED" -> "google_error";
      case "AUTH_APPLE_TOKEN_INVALID", "AUTH_APPLE_EXCHANGE_FAILED" -> "apple_error";
      default -> "server_error";
    };
  }
}
