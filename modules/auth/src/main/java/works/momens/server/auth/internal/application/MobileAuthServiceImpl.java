package works.momens.server.auth.internal.application;

import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.auth.AppleLoginCommand;
import works.momens.server.auth.AppleTokenRevocation;
import works.momens.server.auth.AuthTokens;
import works.momens.server.auth.MobileAuthService;
import works.momens.server.auth.internal.apple.AppleOAuthClient;
import works.momens.server.auth.internal.apple.AppleRefreshTokenStore;
import works.momens.server.auth.internal.apple.AppleTokenVerifier;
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
  private final AppleTokenVerifier appleTokenVerifier;
  private final AppleOAuthClient appleOAuthClient;
  private final AppleRefreshTokenStore appleRefreshTokenStore;
  private final AppleTokenRevocation appleTokenRevocation;
  private final UserService userService;
  private final JwtTokenService jwtTokenService;
  private final TransactionTemplate transactionTemplate;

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

  @Override
  public AuthTokens loginWithAppleToken(AppleLoginCommand command) {
    AppleUserInfo appleUser = appleTokenVerifier.verify(command.identityToken(), command.nonce());
    AppleTokens appleTokens = appleOAuthClient.exchangeCode(command.authorizationCode());
    appleTokenVerifier.verifyExchangedToken(appleTokens.idToken(), appleUser.sub());
    UserProfile user =
        userService.findOrCreateByIdentity(
            IdentityProvider.APPLE, appleUser.sub(), appleUser.email(), command.name(), null);
    saveAppleToken(user.id(), appleTokens.refreshToken());
    return toTokens(jwtTokenService.issueTokenPair(user.id(), ClientType.MOBILE, command.device()));
  }

  /** 로그인하는 사이에 탈퇴가 끝났다면 새로 받은 토큰도 폐기되도록 함께 표시합니다. */
  private void saveAppleToken(UUID userId, String refreshToken) {
    transactionTemplate.executeWithoutResult(status -> {
      boolean active = userService.preventDeletionIfActive(userId);
      appleRefreshTokenStore.save(userId, refreshToken);
      if (!active) {
        appleTokenRevocation.request(userId);
      }
    });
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
