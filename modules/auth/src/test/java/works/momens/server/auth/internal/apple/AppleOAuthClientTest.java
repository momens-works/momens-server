package works.momens.server.auth.internal.apple;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.internal.config.AppleClientRegistration;
import works.momens.server.auth.internal.config.AppleProperties;
import works.momens.server.common.api.BusinessException;

class AppleOAuthClientTest {

  private static final AppleClientRegistration APP =
      new AppleClientRegistration("works.momens.test", null);

  private ECKey key;
  private HttpServer appleServer;
  private int responseStatus;
  private String responseBody;
  private String requestBody;

  @BeforeEach
  void setUp() throws Exception {
    key = new ECKeyGenerator(Curve.P_256).generate();
    appleServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    appleServer.createContext(
        "/auth/token",
        exchange -> {
          requestBody =
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(responseStatus, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    appleServer.createContext(
        "/auth/revoke",
        exchange -> {
          requestBody =
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(responseStatus, -1);
          exchange.close();
        });
    appleServer.start();
  }

  @AfterEach
  void tearDown() {
    appleServer.stop(0);
  }

  @ParameterizedTest
  @DisplayName("앱과 웹에서 발급받은 인가 코드를 각각의 클라이언트에 해당하는 Apple 인증 규격에 따라 토큰으로 교환한다")
  @MethodSource("clients")
  void exchangesCodeWithSignedClientSecret(
      AppleClientRegistration client, String encodedRedirectUri) throws Exception {
    responseStatus = 200;
    responseBody =
        """
        {"access_token":"access","refresh_token":"apple-refresh","id_token":"apple-id-token"}\
        """;

    AppleTokens tokens = client().exchangeCode(client, "auth-code");

    assertThat(tokens).isEqualTo(new AppleTokens("apple-refresh", "apple-id-token"));
    MultiValueMap<String, String> form =
        UriComponentsBuilder.newInstance().query(requestBody).build().getQueryParams();
    assertThat(form.getFirst("grant_type")).isEqualTo("authorization_code");
    assertThat(form.getFirst("client_id")).isEqualTo(client.clientId());
    assertThat(form.getFirst("code")).isEqualTo("auth-code");
    assertThat(form.getFirst("redirect_uri")).isEqualTo(encodedRedirectUri);
    SignedJWT clientSecret = SignedJWT.parse(form.getFirst("client_secret"));
    assertThat(clientSecret.verify(new ECDSAVerifier(key))).isTrue();
    assertThat(clientSecret.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
    assertThat(clientSecret.getHeader().getKeyID()).isEqualTo("test-key-id");
    JWTClaimsSet claims = clientSecret.getJWTClaimsSet();
    assertThat(claims.getIssuer()).isEqualTo("test-team-id");
    assertThat(claims.getSubject()).isEqualTo(client.clientId());
    assertThat(claims.getAudience()).containsExactly("https://appleid.apple.com");
    assertThat(claims.getIssueTime()).isNotNull();
    assertThat(claims.getExpirationTime())
        .isBetween(Date.from(Instant.now()), Date.from(Instant.now().plusSeconds(15_777_000)));
  }

  static Stream<Arguments> clients() {
    return Stream.of(
        arguments(APP, null),
        arguments(
            new AppleClientRegistration(
                "works.momens.test.web", "https://api.example.com/callback"),
            "https%3A%2F%2Fapi.example.com%2Fcallback"));
  }

  @ParameterizedTest
  @DisplayName(
      "유효하지 않은 인가 코드와 그 외 토큰 교환 실패를 각각 AUTH_APPLE_TOKEN_INVALID와 AUTH_APPLE_EXCHANGE_FAILED로 구분한다")
  @MethodSource("failedExchanges")
  void distinguishesInvalidCodeFromExchangeFailure(
      int status, String body, AuthErrorCode expected) {
    responseStatus = status;
    responseBody = body;

    assertThatThrownBy(() -> client().exchangeCode(APP, "auth-code"))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(expected));
  }

  static Stream<Arguments> failedExchanges() {
    return Stream.of(
        arguments(400, "{\"error\":\"invalid_grant\"}", AuthErrorCode.AUTH_APPLE_TOKEN_INVALID),
        arguments(400, "{\"error\":\"invalid_client\"}", AuthErrorCode.AUTH_APPLE_EXCHANGE_FAILED),
        arguments(500, "{}", AuthErrorCode.AUTH_APPLE_EXCHANGE_FAILED),
        arguments(200, "{\"id_token\":\"id\"}", AuthErrorCode.AUTH_APPLE_EXCHANGE_FAILED),
        arguments(200, "{\"refresh_token\":\"rt\"}", AuthErrorCode.AUTH_APPLE_EXCHANGE_FAILED));
  }

  @Test
  @DisplayName("refresh token을 발급받은 client ID로 폐기를 요청한다")
  void revokesRefreshToken() throws Exception {
    responseStatus = 200;

    client().revoke("works.momens.test.web", "apple-refresh");

    MultiValueMap<String, String> form =
        UriComponentsBuilder.newInstance().query(requestBody).build().getQueryParams();
    assertThat(form.getFirst("client_id")).isEqualTo("works.momens.test.web");
    assertThat(form.getFirst("token")).isEqualTo("apple-refresh");
    assertThat(form.getFirst("token_type_hint")).isEqualTo("refresh_token");
    SignedJWT clientSecret = SignedJWT.parse(form.getFirst("client_secret"));
    assertThat(clientSecret.verify(new ECDSAVerifier(key))).isTrue();
    assertThat(clientSecret.getJWTClaimsSet().getSubject()).isEqualTo("works.momens.test.web");
  }

  @ParameterizedTest
  @DisplayName("Apple이 폐기 요청을 거부하거나 처리하지 못하면 예외를 발생시킨다")
  @ValueSource(ints = {400, 503})
  void failsWhenRevocationIsNotAccepted(int status) {
    responseStatus = status;

    assertThatThrownBy(() -> client().revoke(APP.clientId(), "apple-refresh"))
        .isInstanceOf(RestClientResponseException.class);
  }

  private AppleOAuthClient client() throws Exception {
    String privateKey =
        "-----BEGIN PRIVATE KEY-----\n"
            + Base64.getMimeEncoder().encodeToString(key.toPrivateKey().getEncoded())
            + "\n-----END PRIVATE KEY-----\n";
    return new AppleOAuthClient(
        RestClient.create(),
        new AppleProperties(
            APP.clientId(),
            "test-team-id",
            "test-key-id",
            privateKey,
            "token-key",
            null,
            "http://127.0.0.1:" + appleServer.getAddress().getPort() + "/auth/token",
            "http://127.0.0.1:" + appleServer.getAddress().getPort() + "/auth/revoke",
            null));
  }
}
