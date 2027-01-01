package works.momens.server.auth.internal.application;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.auth.AppleLoginCommand;
import works.momens.server.auth.AppleTokenRevocation;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.internal.apple.AppleOAuthClient;
import works.momens.server.auth.internal.apple.AppleRefreshTokenStore;
import works.momens.server.auth.internal.apple.AppleTokenVerifier;
import works.momens.server.auth.internal.apple.AppleTokens;
import works.momens.server.auth.internal.apple.AppleUserInfo;
import works.momens.server.auth.internal.apple.AppleUserName;
import works.momens.server.auth.internal.config.AppleClientRegistration;
import works.momens.server.auth.internal.config.AppleProperties;
import works.momens.server.common.api.BusinessException;
import works.momens.server.user.IdentityProvider;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

/**
 * Apple 로그인에 성공한 계정은 이후 회원 탈퇴 시 Apple 계정과의 연결을 해제할 수 있어야 합니다. 연결 해제에 필요한 refresh token을 확보하지 못한
 * 경우에는 로그인을 완료하지 않습니다.
 */
@Service
@RequiredArgsConstructor
class AppleLoginService {

  private final AppleProperties properties;
  private final AppleTokenVerifier tokenVerifier;
  private final AppleOAuthClient oauthClient;
  private final AppleRefreshTokenStore refreshTokenStore;
  private final AppleTokenRevocation tokenRevocation;
  private final UserService userService;
  private final TransactionTemplate transactionTemplate;

  UserProfile loginWithIdentityToken(AppleLoginCommand command) {
    AppleClientRegistration app = properties.app();
    AppleUserInfo appleUser = tokenVerifier.verify(app, command.identityToken(), command.nonce());
    AppleTokens appleTokens = oauthClient.exchangeCode(app, command.authorizationCode());
    tokenVerifier.verifyExchangedToken(app, appleTokens.idToken(), appleUser.sub());
    return connectAccount(app, appleUser, command.name(), appleTokens.refreshToken());
  }

  String webAuthorizationUrl(String state, String nonce) {
    return oauthClient.authorizationUrl(web(), state, nonce);
  }

  UserProfile loginWithAuthorizationCode(String code, String nonce, String userJson) {
    AppleClientRegistration web = web();
    AppleTokens appleTokens = oauthClient.exchangeCode(web, code);
    AppleUserInfo appleUser = tokenVerifier.verify(web, appleTokens.idToken(), nonce);
    String name = AppleUserName.from(userJson).value();
    return connectAccount(web, appleUser, name, appleTokens.refreshToken());
  }

  private AppleClientRegistration web() {
    if (!properties.isWebConfigured()) {
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_UNCONFIGURED);
    }
    return properties.web();
  }

  private UserProfile connectAccount(
      AppleClientRegistration client, AppleUserInfo appleUser, String name, String refreshToken) {
    UserProfile user =
        userService.findOrCreateByIdentity(
            IdentityProvider.APPLE, appleUser.sub(), appleUser.email(), name, null);
    saveAppleToken(user.id(), client, refreshToken);
    return user;
  }

  /** 로그인하는 사이에 탈퇴가 끝났다면 새로 받은 토큰도 폐기되도록 함께 표시합니다. */
  private void saveAppleToken(UUID userId, AppleClientRegistration client, String refreshToken) {
    transactionTemplate.executeWithoutResult(status -> {
      boolean active = userService.preventDeletionIfActive(userId);
      refreshTokenStore.save(userId, client, refreshToken);
      if (!active) {
        tokenRevocation.request(userId);
      }
    });
  }
}
