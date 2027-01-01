package works.momens.server.auth.internal.config;

import jakarta.validation.constraints.NotBlank;
import java.util.stream.Stream;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("momens.auth.apple")
public record AppleProperties(
    String clientId,
    String teamId,
    String keyId,
    String privateKey,
    String tokenKey,
    @NotBlank String jwkSetUri,
    @NotBlank String tokenUri,
    @NotBlank String revokeUri,
    AppleClientRegistration web) {

  static final String DEFAULT_JWK_SET_URI = "https://appleid.apple.com/auth/keys";
  static final String DEFAULT_TOKEN_URI = "https://appleid.apple.com/auth/token";
  static final String DEFAULT_REVOKE_URI = "https://appleid.apple.com/auth/revoke";

  public AppleProperties {
    if (jwkSetUri == null) {
      jwkSetUri = DEFAULT_JWK_SET_URI;
    }
    if (tokenUri == null) {
      tokenUri = DEFAULT_TOKEN_URI;
    }
    if (revokeUri == null) {
      revokeUri = DEFAULT_REVOKE_URI;
    }
    if (web == null) {
      web = new AppleClientRegistration(null, null);
    }
  }

  /**
   * Apple 로그인을 사용하는 데 필요한 설정이 모두 완료되었는지 확인합니다. Apple 로그인 설정이 없는 환경에서도 서버 기동과 다른 로그인 수단의 이용은 가능해야
   * 합니다.
   */
  public boolean isConfigured() {
    return Stream.of(clientId, teamId, keyId, privateKey, tokenKey).allMatch(StringUtils::hasText);
  }

  public boolean isWebConfigured() {
    return isConfigured()
        && StringUtils.hasText(web.clientId())
        && StringUtils.hasText(web.redirectUri());
  }

  public AppleClientRegistration app() {
    return new AppleClientRegistration(clientId, null);
  }
}
