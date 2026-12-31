package works.momens.server.auth.internal.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.auth.AppleTokenRevocation;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.internal.apple.AppleOAuthClient;
import works.momens.server.auth.internal.apple.AppleRefreshTokenStore;
import works.momens.server.auth.internal.apple.AppleTokenVerifier;
import works.momens.server.auth.internal.config.AppleClientRegistration;
import works.momens.server.auth.internal.config.AppleProperties;
import works.momens.server.auth.internal.google.GoogleOAuthClient;
import works.momens.server.auth.internal.google.GoogleUserInfo;
import works.momens.server.auth.internal.jwt.JwtTokenService;
import works.momens.server.auth.internal.jwt.TokenPair;
import works.momens.server.auth.internal.refresh.ClientType;
import works.momens.server.common.api.BusinessException;
import works.momens.server.user.AvatarPreference;
import works.momens.server.user.IdentityProvider;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

class WebAuthServiceTest {

  private final GoogleOAuthClient googleOAuthClient = mock(GoogleOAuthClient.class);
  private final UserService userService = mock(UserService.class);
  private final JwtTokenService jwtTokenService = mock(JwtTokenService.class);
  private final WebAuthService service =
      new WebAuthService(
          googleOAuthClient, mock(AppleLoginService.class), userService, jwtTokenService);

  @Test
  @DisplayName("handshake가 유효하면 Google 사용자로 web 토큰을 발급한다")
  void completeLoginValidatesHandshakeThenIssuesWebTokens() {
    UUID userId = UUID.randomUUID();
    UserProfile profile =
        new UserProfile(
            userId,
            "hong@momens.works",
            "홍길동",
            null,
            "pic",
            AvatarPreference.PHOTO,
            Instant.now(),
            Instant.now(),
            false);
    when(googleOAuthClient.exchangeCode("auth-code", "verifier")).thenReturn("google-access");
    when(googleOAuthClient.fetchUserInfo("google-access"))
        .thenReturn(new GoogleUserInfo("google-sub", "hong@momens.works", "홍길동", "pic"));
    when(userService.findOrCreateByIdentity(
            IdentityProvider.GOOGLE, "google-sub", "hong@momens.works", "홍길동", "pic"))
        .thenReturn(profile);
    when(jwtTokenService.issueTokenPair(userId, ClientType.WEB, null))
        .thenReturn(new TokenPair("access-jwt", "refresh-token", 900));

    TokenPair tokens =
        service.completeGoogleLogin("auth-code", "state-xyz", "state-xyz", "verifier");

    assertThat(tokens.accessToken()).isEqualTo("access-jwt");
    assertThat(tokens.refreshToken()).isEqualTo("refresh-token");
  }

  @Test
  @DisplayName("state와 state cookie가 다르면 AUTH_OAUTH_STATE_INVALID로 거부하고 외부 호출을 하지 않는다")
  void completeLoginRejectsWhenStateMismatch() {
    assertHandshakeRejected("auth-code", "state-a", "state-b", "verifier");
  }

  @Test
  @DisplayName("state가 없으면 AUTH_OAUTH_STATE_INVALID로 거부하고 외부 호출을 하지 않는다")
  void completeLoginRejectsWhenStateMissing() {
    assertHandshakeRejected("auth-code", null, "state-xyz", "verifier");
  }

  @Test
  @DisplayName("state cookie가 없으면 AUTH_OAUTH_STATE_INVALID로 거부하고 외부 호출을 하지 않는다")
  void completeLoginRejectsWhenStateCookieMissing() {
    assertHandshakeRejected("auth-code", "state-xyz", null, "verifier");
  }

  @Test
  @DisplayName("code가 없으면 AUTH_OAUTH_STATE_INVALID로 거부하고 외부 호출을 하지 않는다")
  void completeLoginRejectsWhenCodeMissing() {
    assertHandshakeRejected(null, "state-xyz", "state-xyz", "verifier");
  }

  @Test
  @DisplayName("code verifier가 없으면 AUTH_OAUTH_STATE_INVALID로 거부하고 외부 호출을 하지 않는다")
  void completeLoginRejectsWhenCodeVerifierMissing() {
    assertHandshakeRejected("auth-code", "state-xyz", "state-xyz", null);
  }

  @Test
  @DisplayName("code가 공백이면 AUTH_OAUTH_STATE_INVALID로 거부하고 외부 호출을 하지 않는다")
  void completeLoginRejectsBlankCode() {
    assertHandshakeRejected("  ", "state-xyz", "state-xyz", "verifier");
  }

  @ParameterizedTest
  @CsvSource({"'', https://api.example.com/callback", "works.momens.test.web, ''"})
  @DisplayName(
      "Services ID와 Redirect URI 중 하나라도 빈 문자열로 설정되어 있으면 웹 Apple 로그인 요청을 AUTH_APPLE_UNCONFIGURED로 거부한다")
  void startAppleLoginRejectsBlankWebSetting(String clientId, String redirectUri) {
    AppleProperties properties =
        new AppleProperties(
            "works.momens.test",
            "team-id",
            "key-id",
            "private-key",
            "token-key",
            null,
            null,
            null,
            new AppleClientRegistration(clientId, redirectUri));
    AppleLoginService appleLoginService =
        new AppleLoginService(
            properties,
            mock(AppleTokenVerifier.class),
            mock(AppleOAuthClient.class),
            mock(AppleRefreshTokenStore.class),
            mock(AppleTokenRevocation.class),
            userService,
            mock(TransactionTemplate.class));
    WebAuthService service =
        new WebAuthService(googleOAuthClient, appleLoginService, userService, jwtTokenService);

    assertThatThrownBy(service::startAppleLogin)
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(AuthErrorCode.AUTH_APPLE_UNCONFIGURED));
  }

  private void assertHandshakeRejected(
      String code, String state, String stateCookie, String codeVerifier) {
    assertThatThrownBy(() -> service.completeGoogleLogin(code, state, stateCookie, codeVerifier))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(AuthErrorCode.AUTH_OAUTH_STATE_INVALID);
    // 검증 실패 시 외부 호출·발급을 건드리지 않습니다.
    verifyNoInteractions(googleOAuthClient, userService, jwtTokenService);
  }
}
