package works.momens.server.auth.internal.application;

import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import works.momens.server.auth.AppleLoginCommand;
import works.momens.server.auth.AuthTokens;
import works.momens.server.auth.MobileAuthService;
import works.momens.server.auth.internal.apple.AppleIdentityTokenVerifier;
import works.momens.server.auth.internal.apple.AppleOAuthClient;
import works.momens.server.auth.internal.apple.AppleRefreshTokenStore;
import works.momens.server.auth.internal.apple.AppleTokens;
import works.momens.server.auth.internal.apple.AppleUserInfo;
import works.momens.server.auth.internal.google.GoogleIdTokenVerifier;
import works.momens.server.auth.internal.google.GoogleUserInfo;
import works.momens.server.auth.internal.jwt.JwtTokenService;
import works.momens.server.auth.internal.jwt.TokenPair;
import works.momens.server.auth.internal.refresh.ClientType;
import works.momens.server.user.IdentityProvider;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

@Service
@RequiredArgsConstructor
class MobileAuthServiceImpl implements MobileAuthService {

  private final GoogleIdTokenVerifier googleIdTokenVerifier;
  private final AppleIdentityTokenVerifier appleIdentityTokenVerifier;
  private final AppleOAuthClient appleOAuthClient;
  private final AppleRefreshTokenStore appleRefreshTokenStore;
  private final UserService userService;
  private final JwtTokenService jwtTokenService;

  /**
   * Google ID 토큰 검증은 외부 호출이 섞일 수 있어 트랜잭션 밖에서 먼저 수행합니다. 이후 user upsert와 token 발급은 각자의 트랜잭션에서 처리하며,
   * 검증 실패 시 DB를 건드리지 않습니다.
   */
  @Override
  public AuthTokens loginWithGoogleToken(String idToken, String device) {
    GoogleUserInfo googleUser = googleIdTokenVerifier.verify(idToken);
    UserProfile user =
        userService.findOrCreateByIdentity(
            IdentityProvider.GOOGLE,
            googleUser.sub(),
            googleUser.email(),
            googleUser.name(),
            googleUser.picture());
    return toTokens(jwtTokenService.issueTokenPair(user.id(), ClientType.MOBILE, device));
  }

  /**
   * Apple 인증 정보가 유효하고 회원 탈퇴에 필요한 Apple refresh token이 안전하게 저장된 경우에만 모먼스 세션을 발급합니다.
   *
   * <p>로그인 과정에서 일부 작업이 실패하더라도 동일한 Apple 계정으로 다시 로그인하면 기존 계정을 사용하며, 계정이 중복 생성되지 않습니다.
   */
  @Override
  public AuthTokens loginWithAppleToken(AppleLoginCommand command) {
    AppleUserInfo appleUser =
        appleIdentityTokenVerifier.verify(command.identityToken(), command.nonce());
    AppleTokens appleTokens = appleOAuthClient.exchangeCode(command.authorizationCode());
    appleIdentityTokenVerifier.verifyExchangedToken(
        appleTokens.idToken(), command.nonce(), appleUser.sub());
    UserProfile user =
        userService.findOrCreateByIdentity(
            IdentityProvider.APPLE, appleUser.sub(), appleUser.email(), command.name(), null);
    appleRefreshTokenStore.save(user.id(), appleTokens.refreshToken());
    return toTokens(jwtTokenService.issueTokenPair(user.id(), ClientType.MOBILE, command.device()));
  }

  @Override
  public AuthTokens refresh(String refreshToken) {
    return toTokens(jwtTokenService.refresh(refreshToken));
  }

  @Override
  public Optional<UUID> logout(String refreshToken) {
    return jwtTokenService.revoke(refreshToken);
  }

  private static AuthTokens toTokens(TokenPair tokenPair) {
    return new AuthTokens(
        tokenPair.accessToken(), tokenPair.refreshToken(), tokenPair.expiresInSeconds());
  }
}
