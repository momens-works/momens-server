package works.momens.server.auth.internal.apple;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.internal.config.AppleProperties;
import works.momens.server.common.api.BusinessException;

@Slf4j
@Service
public class AppleIdentityTokenVerifier {

  private static final String ISSUER = "https://appleid.apple.com";

  private final JwtDecoder decoder;

  AppleIdentityTokenVerifier(AppleProperties properties) {
    this.decoder = properties.isConfigured() ? appleJwtDecoder(properties) : null;
  }

  public AppleUserInfo verify(String identityToken, String nonce) {
    Jwt jwt = verifyToken("identity", identityToken, nonce);
    String email = jwt.getClaimAsString("email");
    if (!StringUtils.hasText(email)
        || !Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))) {
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_EMAIL_NOT_VERIFIED);
    }
    return new AppleUserInfo(jwt.getSubject(), email);
  }

  /**
   * 앱에서 전달한 identity token과 인가 코드가 동일한 인증 과정에서 발급되었는지 검증합니다. 다른 Apple 계정의 refresh token이 모먼스 계정에
   * 연결되는 것을 방지합니다.
   */
  public void verifyExchangedToken(String exchangedIdToken, String nonce, String sub) {
    Jwt jwt = verifyToken("exchanged", exchangedIdToken, nonce);
    if (!sub.equals(jwt.getSubject())) {
      log.warn("apple token rejected: token=exchanged reason=sub mismatch");
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID);
    }
  }

  private Jwt verifyToken(String tokenType, String token, String nonce) {
    if (decoder == null) {
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_UNCONFIGURED);
    }
    Jwt jwt = decode(tokenType, token);
    if (!sha256Hex(nonce).equals(jwt.getClaimAsString("nonce"))) {
      log.warn(
          "apple token rejected: token={} reason={}",
          tokenType,
          jwt.hasClaim("nonce") ? "nonce mismatch" : "nonce missing");
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID);
    }
    return jwt;
  }

  private Jwt decode(String tokenType, String token) {
    try {
      return decoder.decode(token);
    } catch (BadJwtException e) {
      log.warn("apple token rejected: token={} reason={}", tokenType, e.getMessage());
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID);
    } catch (JwtException e) {
      log.warn("apple public key lookup failed: {}", e.getMessage());
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_EXCHANGE_FAILED);
    }
  }

  private static JwtDecoder appleJwtDecoder(AppleProperties properties) {
    NimbusJwtDecoder jwtDecoder = NimbusJwtDecoder.withJwkSetUri(properties.jwkSetUri()).build();
    jwtDecoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            new JwtTimestampValidator(),
            new JwtIssuerValidator(ISSUER),
            new JwtAudienceValidator(properties.clientId())));
    return jwtDecoder;
  }

  private static String sha256Hex(String value) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 algorithm is not available", e);
    }
  }
}
