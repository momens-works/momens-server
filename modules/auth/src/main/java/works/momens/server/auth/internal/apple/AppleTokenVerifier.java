package works.momens.server.auth.internal.apple;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.internal.config.AppleClientRegistration;
import works.momens.server.auth.internal.config.AppleProperties;
import works.momens.server.common.api.BusinessException;

@Slf4j
@Service
public class AppleTokenVerifier {

  private static final String ISSUER = "https://appleid.apple.com";

  private final JwtDecoder decoder;

  AppleTokenVerifier(AppleProperties properties) {
    this.decoder = properties.isConfigured() ? appleJwtDecoder(properties) : null;
  }

  public AppleUserInfo verify(AppleClientRegistration client, String identityToken, String nonce) {
    Jwt jwt = decodeIssuedTo(client, "identity", identityToken);
    if (!sha256Hex(nonce).equals(jwt.getClaimAsString("nonce"))) {
      log.warn(
          "apple token rejected: token=identity reason={}",
          jwt.hasClaim("nonce") ? "nonce mismatch" : "nonce missing");
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID);
    }
    String email = jwt.getClaimAsString("email");
    if (!StringUtils.hasText(email)
        || !Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))) {
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_EMAIL_NOT_VERIFIED);
    }
    return new AppleUserInfo(jwt.getSubject(), email);
  }

  /**
   * 앱에서 전달한 identity token과 인가 코드가 동일한 Apple 계정에서 발급되었는지 검증합니다. 다른 Apple 계정의 refresh token이 모먼스 계정에
   * 연결되는 것을 방지하기 위함입니다.
   *
   * <p>Apple 문서에는 인가 코드 교환으로 발급받은 ID token에 nonce가 포함되는지 명시되어 있지 않으므로, 교환 응답의 nonce는 검증하지 않습니다.
   */
  public void verifyExchangedToken(
      AppleClientRegistration client, String exchangedIdToken, String sub) {
    Jwt jwt = decodeIssuedTo(client, "exchanged", exchangedIdToken);
    if (!sub.equals(jwt.getSubject())) {
      log.warn("apple token rejected: token=exchanged reason=sub mismatch");
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID);
    }
  }

  public AppleAccountNotification verifyNotification(String payload) {
    Jwt jwt = decode("notification", payload);
    if (!jwt.hasClaim("events")) {
      log.warn("apple token rejected: token=notification reason=events missing");
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID);
    }
    return AppleAccountNotification.from(jwt);
  }

  private Jwt decodeIssuedTo(AppleClientRegistration client, String tokenType, String token) {
    Jwt jwt = decode(tokenType, token);
    if (!jwt.getAudience().contains(client.clientId())) {
      log.warn("apple token rejected: token={} reason=audience mismatch", tokenType);
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID);
    }
    return jwt;
  }

  private Jwt decode(String tokenType, String token) {
    if (decoder == null) {
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_UNCONFIGURED);
    }
    try {
      return decoder.decode(token);
    } catch (BadJwtException e) {
      // 서명 검증 전에 발생한 예외의 메시지에는 외부에서 전달한 토큰의 값이 포함될 수 있으므로, 미리 정의한 거부 사유만 기록합니다.
      String reason =
          e instanceof JwtValidationException
              ? e.getMessage()
              : "malformed token or invalid signature";
      log.warn("apple token rejected: token={} reason={}", tokenType, reason);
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
            issuedToAppOrWeb(properties)));
    return jwtDecoder;
  }

  private static OAuth2TokenValidator<Jwt> issuedToAppOrWeb(AppleProperties properties) {
    Set<String> clientIds =
        Stream.of(properties.app(), properties.web())
            .map(AppleClientRegistration::clientId)
            .filter(StringUtils::hasText)
            .collect(Collectors.toUnmodifiableSet());
    return new JwtClaimValidator<Collection<String>>(
        JwtClaimNames.AUD,
        audiences -> audiences != null && !Collections.disjoint(audiences, clientIds));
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
