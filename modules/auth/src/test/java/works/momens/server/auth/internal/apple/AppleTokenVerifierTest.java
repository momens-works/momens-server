package works.momens.server.auth.internal.apple;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.util.JSONObjectUtils;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.internal.config.AppleClientRegistration;
import works.momens.server.auth.internal.config.AppleProperties;
import works.momens.server.common.api.BusinessException;

class AppleTokenVerifierTest {

  private static final AppleClientRegistration APP =
      new AppleClientRegistration("works.momens.test", null);
  private static final AppleClientRegistration WEB =
      new AppleClientRegistration("works.momens.test.web", "https://api.example.com/callback");
  private static final String NONCE = "raw-nonce";
  private static final String NONCE_SHA256 =
      "2c5d107938053a2275f022c153c9a71f65ee07754b8bca543ee97a0c3cc66990";

  private RSAKey key;
  private HttpServer appleServer;
  private int keysStatus = 200;
  private AppleTokenVerifier verifier;

  @BeforeEach
  void setUp() throws Exception {
    key = new RSAKeyGenerator(2048).keyID("test-key").generate();
    byte[] jwks = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
    appleServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    appleServer.createContext(
        "/auth/keys",
        exchange -> {
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(keysStatus, jwks.length);
          exchange.getResponseBody().write(jwks);
          exchange.close();
        });
    appleServer.start();
    verifier =
        new AppleTokenVerifier(
            new AppleProperties(
                APP.clientId(),
                "team-id",
                "key-id",
                "private-key",
                "token-key",
                "http://127.0.0.1:" + appleServer.getAddress().getPort() + "/auth/keys",
                null,
                null,
                WEB));
  }

  @AfterEach
  void tearDown() {
    appleServer.stop(0);
  }

  @ParameterizedTest
  @DisplayName("유효한 Apple identity token에서 사용자 식별자와 이메일을 확인할 수 있다")
  @MethodSource("verifiedEmailClaims")
  void extractsSubAndEmailFromValidToken(Object emailVerified) throws Exception {
    String token = identityToken(claims -> claims.claim("email_verified", emailVerified));

    AppleUserInfo user = verifier.verify(APP, token, NONCE);

    assertThat(user).isEqualTo(new AppleUserInfo("apple-sub", "user@example.com"));
  }

  static Stream<Object> verifiedEmailClaims() {
    return Stream.of(true, "true");
  }

  @ParameterizedTest
  @DisplayName("issuer, audience, 만료 시각, nonce 중 하나라도 유효하지 않으면 AUTH_APPLE_TOKEN_INVALID로 거부한다")
  @MethodSource("invalidClaims")
  void rejectsInvalidToken(UnaryOperator<JWTClaimsSet.Builder> invalidClaim) throws Exception {
    String token = identityToken(invalidClaim);

    assertThatThrownBy(() -> verifier.verify(APP, token, NONCE))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID));
  }

  static Stream<Arguments> invalidClaims() {
    return Stream.of(
        invalidClaim("iss", claims -> claims.issuer("https://accounts.google.com")),
        invalidClaim("aud", claims -> claims.audience(WEB.clientId())),
        invalidClaim(
            "exp",
            claims ->
                claims
                    .issueTime(Date.from(Instant.now().minusSeconds(600)))
                    .expirationTime(Date.from(Instant.now().minusSeconds(300)))),
        invalidClaim("nonce", claims -> claims.claim("nonce", NONCE)),
        invalidClaim("nonce missing", claims -> claims.claim("nonce", null)));
  }

  @Test
  @DisplayName("Apple 공개 키에 대응하지 않는 키로 서명한 identity token은 AUTH_APPLE_TOKEN_INVALID로 거부한다")
  void rejectsTokenSignedWithAnotherKey() throws Exception {
    RSAKey otherKey = new RSAKeyGenerator(2048).keyID(key.getKeyID()).generate();
    String token = identityToken(otherKey, UnaryOperator.identity());

    assertThatThrownBy(() -> verifier.verify(APP, token, NONCE))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID));
  }

  @Test
  @DisplayName("Apple 공개 키 조회에 실패하면 AUTH_APPLE_EXCHANGE_FAILED를 반환한다")
  void failsWhenAppleKeysAreUnavailable() throws Exception {
    keysStatus = 503;
    String token = identityToken(UnaryOperator.identity());

    assertThatThrownBy(() -> verifier.verify(APP, token, NONCE))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(AuthErrorCode.AUTH_APPLE_EXCHANGE_FAILED));
  }

  @ParameterizedTest
  @DisplayName("이메일이 없거나 이메일 인증이 완료되지 않았으면 AUTH_APPLE_EMAIL_NOT_VERIFIED로 거부한다")
  @MethodSource("unverifiedEmailClaims")
  void rejectsMissingOrUnverifiedEmail(UnaryOperator<JWTClaimsSet.Builder> invalidClaim)
      throws Exception {
    String token = identityToken(invalidClaim);

    assertThatThrownBy(() -> verifier.verify(APP, token, NONCE))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e ->
                assertThat(e.getErrorCode())
                    .isEqualTo(AuthErrorCode.AUTH_APPLE_EMAIL_NOT_VERIFIED));
  }

  static Stream<Arguments> unverifiedEmailClaims() {
    return Stream.of(
        invalidClaim("email missing", claims -> claims.claim("email", null)),
        invalidClaim("email_verified false", claims -> claims.claim("email_verified", false)),
        invalidClaim("email_verified \"false\"", claims -> claims.claim("email_verified", "false")),
        invalidClaim("email_verified missing", claims -> claims.claim("email_verified", null)));
  }

  @ParameterizedTest
  @DisplayName(
      "인가 코드 교환으로 발급받은 identity token의 sub가 앱에서 전달한 identity token의 sub와 일치하지 않거나 aud가 로그인에 사용한 클라이언트 식별자와 일치하지 않으면 AUTH_APPLE_TOKEN_INVALID로 거부한다")
  @MethodSource("exchangedTokenMismatches")
  void rejectsExchangedTokenOfAnotherAccountOrClient(UnaryOperator<JWTClaimsSet.Builder> mismatch)
      throws Exception {
    String exchangedToken = identityToken(mismatch);

    assertThatThrownBy(() -> verifier.verifyExchangedToken(APP, exchangedToken, "apple-sub"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID));
  }

  static Stream<Arguments> exchangedTokenMismatches() {
    return Stream.of(
        invalidClaim("sub", claims -> claims.subject("other-sub")),
        invalidClaim("aud", claims -> claims.audience(WEB.clientId())));
  }

  @ParameterizedTest
  @DisplayName("지원하는 알림 형식과 대상 클라이언트에 관계없이 동일한 내용의 Apple 계정 변경 알림은 같은 의미로 해석한다")
  @MethodSource("accountDeletedEvents")
  void readsSameNotificationFromEveryKnownFormat(String audience, Object events) throws Exception {
    String payload = notification(audience, events);

    assertThat(verifier.verifyNotification(payload))
        .isEqualTo(
            new AppleAccountNotification("apple-sub", Instant.parse("2026-12-27T09:00:00Z"), true));
  }

  static Stream<Arguments> accountDeletedEvents() {
    long seconds = Instant.parse("2026-12-27T09:00:00Z").getEpochSecond();
    return Stream.of(
        argumentSet("documented format", APP.clientId(), events(seconds)),
        argumentSet(
            "events as JSON string", APP.clientId(), JSONObjectUtils.toJSONString(events(seconds))),
        argumentSet("event_time in milliseconds", APP.clientId(), events(seconds * 1000)),
        argumentSet("sent for the web client", WEB.clientId(), events(seconds)));
  }

  @Test
  @DisplayName("앱과 웹 이외의 클라이언트에 발급된 Apple 계정 변경 알림은 AUTH_APPLE_TOKEN_INVALID로 거부한다")
  void rejectsNotificationIssuedToUnknownClient() throws Exception {
    String payload = notification("works.momens.other", events(Instant.now().getEpochSecond()));

    assertThatThrownBy(() -> verifier.verifyNotification(payload))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID));
  }

  @Test
  @DisplayName("로그인용 identity token을 계정 변경 알림으로 전달하면 AUTH_APPLE_TOKEN_INVALID로 거부한다")
  void rejectsIdentityTokenSentAsNotification() throws Exception {
    String token = identityToken(UnaryOperator.identity());

    assertThatThrownBy(() -> verifier.verifyNotification(token))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID));
  }

  private String notification(String audience, Object events) throws Exception {
    return sign(
        key,
        new JWTClaimsSet.Builder()
            .issuer("https://appleid.apple.com")
            .audience(audience)
            .issueTime(new Date())
            .claim("events", events)
            .build());
  }

  private static Map<String, Object> events(long eventTime) {
    return Map.of("type", "account-deleted", "sub", "apple-sub", "event_time", eventTime);
  }

  private static Arguments invalidClaim(
      String name, UnaryOperator<JWTClaimsSet.Builder> invalidClaim) {
    return argumentSet(name, invalidClaim);
  }

  private String identityToken(UnaryOperator<JWTClaimsSet.Builder> customizer) throws Exception {
    return identityToken(key, customizer);
  }

  private static String identityToken(
      RSAKey signingKey, UnaryOperator<JWTClaimsSet.Builder> customizer) throws Exception {
    Instant now = Instant.now();
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer("https://appleid.apple.com")
            .audience(APP.clientId())
            .subject("apple-sub")
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(300)))
            .claim("nonce", NONCE_SHA256)
            .claim("email", "user@example.com")
            .claim("email_verified", true);
    return sign(signingKey, customizer.apply(claims).build());
  }

  private static String sign(RSAKey signingKey, JWTClaimsSet claims) throws Exception {
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(), claims);
    jwt.sign(new RSASSASigner(signingKey));
    return jwt.serialize();
  }
}
