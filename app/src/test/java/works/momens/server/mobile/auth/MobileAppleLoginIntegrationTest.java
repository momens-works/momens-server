package works.momens.server.mobile.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.encrypt.AesGcmBytesEncryptor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import works.momens.server.auth.internal.apple.AppleRefreshTokenStore;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MobileAppleLoginIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final String CLIENT_ID = "works.momens.test";
  private static final String NONCE = "raw-nonce";
  private static final String NONCE_SHA256 =
      "2c5d107938053a2275f022c153c9a71f65ee07754b8bca543ee97a0c3cc66990";
  private static final byte[] TOKEN_KEY = new byte[32];
  private static final RSAKey APPLE_KEY;
  private static final HttpServer APPLE_SERVER;

  static {
    new SecureRandom().nextBytes(TOKEN_KEY);
    try {
      APPLE_KEY = new RSAKeyGenerator(2048).keyID("apple-key").generate();
      APPLE_SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    } catch (JOSEException | IOException e) {
      throw new ExceptionInInitializerError(e);
    }
    APPLE_SERVER.createContext(
        "/auth/keys",
        exchange -> respond(exchange, new JWKSet(APPLE_KEY.toPublicJWK()).toString()));
    APPLE_SERVER.createContext("/auth/token", MobileAppleLoginIntegrationTest::exchangeCode);
    APPLE_SERVER.start();
  }

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbcTemplate;
  @MockitoSpyBean private AppleRefreshTokenStore appleRefreshTokenStore;

  @DynamicPropertySource
  static void appleProperties(DynamicPropertyRegistry registry) throws JOSEException {
    String privateKey =
        "-----BEGIN PRIVATE KEY-----\n"
            + Base64.getEncoder()
                .encodeToString(
                    new ECKeyGenerator(Curve.P_256).generate().toPrivateKey().getEncoded())
            + "\n-----END PRIVATE KEY-----";
    String appleUri = "http://127.0.0.1:" + APPLE_SERVER.getAddress().getPort();
    registry.add("momens.auth.apple.client-id", () -> CLIENT_ID);
    registry.add("momens.auth.apple.team-id", () -> "test-team-id");
    registry.add("momens.auth.apple.key-id", () -> "test-key-id");
    registry.add("momens.auth.apple.private-key", () -> privateKey);
    registry.add(
        "momens.auth.apple.token-key", () -> Base64.getEncoder().encodeToString(TOKEN_KEY));
    registry.add("momens.auth.apple.jwk-set-uri", () -> appleUri + "/auth/keys");
    registry.add("momens.auth.apple.token-uri", () -> appleUri + "/auth/token");
  }

  @AfterAll
  static void stopAppleServer() {
    APPLE_SERVER.stop(0);
  }

  @Test
  @DisplayName("동일한 Apple 계정으로 다시 로그인하면 기존 계정과 이름이 유지되고 새로 발급받은 Apple refresh token이 암호화되어 저장된다")
  void reloginKeepsAccountAndReplacesEncryptedToken() throws Exception {
    login("relogin-sub", codeFor("relogin-sub", "first-refresh"), "first login name")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.access_token").isNotEmpty())
        .andExpect(jsonPath("$.refresh_token").isNotEmpty());
    UUID userId = userIdOf("relogin-sub");

    login("relogin-sub", codeFor("relogin-sub", "second-refresh"), "second login name")
        .andExpect(status().isOk());

    assertThat(userIdOf("relogin-sub")).isEqualTo(userId);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT name FROM users WHERE id = ?", String.class, userId))
        .isEqualTo("first login name");
    byte[] encrypted =
        jdbcTemplate.queryForObject(
            "SELECT refresh_token_enc FROM apple_refresh_tokens WHERE user_id = ?",
            byte[].class,
            userId);
    byte[] decrypted =
        AesGcmBytesEncryptor.withSecretKey(new SecretKeySpec(TOKEN_KEY, "AES"))
            .build()
            .decrypt(encrypted);
    assertThat(new String(decrypted, StandardCharsets.UTF_8)).isEqualTo("second-refresh");
  }

  @Test
  @DisplayName(
      "다른 Apple 계정에서 발급받은 인가 코드로 로그인을 요청하면 HTTP 401 AUTH_APPLE_TOKEN_INVALID를 반환하고 신규 계정을 생성하지 않는다")
  void rejectsCodeOfAnotherAppleAccountWithoutCreatingUser() throws Exception {
    login("victim-sub", codeFor("attacker-sub", "attacker-refresh"), "")
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_APPLE_TOKEN_INVALID"));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM users WHERE email IN (?, ?)",
                Integer.class,
                emailOf("victim-sub"),
                emailOf("attacker-sub")))
        .isZero();
  }

  @Test
  @DisplayName("Apple refresh token 저장에 실패하면 로그인 요청을 거부하고 모먼스 세션을 발급하지 않는다")
  void failsLoginWithoutIssuingSessionWhenAppleRefreshTokenIsNotSaved() throws Exception {
    doThrow(new DataAccessResourceFailureException("save failed"))
        .when(appleRefreshTokenStore)
        .save(any(), any());

    login("unsaved-sub", codeFor("unsaved-sub", "unsaved-refresh"), "")
        .andExpect(status().isInternalServerError());

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ?",
                Integer.class,
                userIdOf("unsaved-sub")))
        .isZero();
  }

  private ResultActions login(String sub, String code, String name) throws Exception {
    return mockMvc.perform(
        post("/api/auth/apple/token")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"identity_token":"%s","authorization_code":"%s","nonce":"%s","name":"%s"}\
                """
                    .formatted(idToken(sub, NONCE_SHA256), code, NONCE, name)));
  }

  private UUID userIdOf(String sub) {
    return jdbcTemplate.queryForObject(
        "SELECT user_id FROM user_identities WHERE provider = 'apple' AND provider_user_id = ?",
        UUID.class,
        sub);
  }

  private static String codeFor(String sub, String refreshToken) {
    return sub + ":" + refreshToken;
  }

  private static String emailOf(String sub) {
    return sub + "@example.com";
  }

  private static void exchangeCode(HttpExchange exchange) throws IOException {
    String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    String code =
        Arrays.stream(form.split("&"))
            .filter(parameter -> parameter.startsWith("code="))
            .map(parameter -> URLDecoder.decode(parameter.substring(5), StandardCharsets.UTF_8))
            .findFirst()
            .orElseThrow();
    String[] subAndRefreshToken = code.split(":");
    respond(
        exchange,
        """
        {"access_token":"access","refresh_token":"%s","id_token":"%s"}\
        """
            .formatted(subAndRefreshToken[1], idToken(subAndRefreshToken[0], null)));
  }

  private static String idToken(String sub, String nonce) {
    Instant now = Instant.now();
    try {
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(APPLE_KEY.getKeyID()).build(),
              new JWTClaimsSet.Builder()
                  .issuer("https://appleid.apple.com")
                  .audience(CLIENT_ID)
                  .subject(sub)
                  .claim("email", emailOf(sub))
                  .claim("email_verified", true)
                  .claim("nonce", nonce)
                  .issueTime(Date.from(now))
                  .expirationTime(Date.from(now.plusSeconds(600)))
                  .build());
      jwt.sign(new RSASSASigner(APPLE_KEY));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void respond(HttpExchange exchange, String json) throws IOException {
    byte[] body = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(200, body.length);
    exchange.getResponseBody().write(body);
    exchange.close();
  }
}
