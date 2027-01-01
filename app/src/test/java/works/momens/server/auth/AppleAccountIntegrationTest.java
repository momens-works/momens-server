package works.momens.server.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.encrypt.AesGcmBytesEncryptor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;
import works.momens.server.accountdeletion.AccountDeletion;
import works.momens.server.auth.internal.apple.AppleRefreshTokenStore;
import works.momens.server.auth.internal.application.AppleTokenRevocationService;
import works.momens.server.auth.internal.config.AppleClientRegistration;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.IdentityProvider;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AppleAccountIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final String CLIENT_ID = "works.momens.test";
  private static final String WEB_CLIENT_ID = "works.momens.test.web";
  private static final AppleClientRegistration APP = new AppleClientRegistration(CLIENT_ID, null);
  private static final AppleClientRegistration WEB =
      new AppleClientRegistration(WEB_CLIENT_ID, null);
  private static final String NONCE = "raw-nonce";
  private static final String NONCE_SHA256 =
      "2c5d107938053a2275f022c153c9a71f65ee07754b8bca543ee97a0c3cc66990";
  private static final byte[] TOKEN_KEY = new byte[32];
  private static final RSAKey APPLE_KEY;
  private static final HttpServer APPLE_SERVER;
  private static final List<String> REVOKE_REQUESTS = new CopyOnWriteArrayList<>();
  private static volatile int revokeStatus;
  private static volatile Runnable onRevoke = () -> {};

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
    APPLE_SERVER.createContext("/auth/token", AppleAccountIntegrationTest::exchangeCode);
    APPLE_SERVER.createContext("/auth/revoke", AppleAccountIntegrationTest::revokeToken);
    APPLE_SERVER.start();
  }

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private MobileAuthService mobileAuthService;
  @Autowired private PlatformTransactionManager transactionManager;
  @Autowired private AccountDeletion accountDeletion;
  @Autowired private AppleTokenRevocationService appleTokenRevocationService;
  @MockitoSpyBean private AppleRefreshTokenStore appleRefreshTokenStore;
  @MockitoSpyBean private UserService userService;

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
    registry.add("momens.auth.apple.web.client-id", () -> WEB_CLIENT_ID);
    registry.add(
        "momens.auth.apple.web.redirect-uri",
        () -> "https://api.example.com/api/auth/apple/callback");
    registry.add("momens.auth.apple.team-id", () -> "test-team-id");
    registry.add("momens.auth.apple.key-id", () -> "test-key-id");
    registry.add("momens.auth.apple.private-key", () -> privateKey);
    registry.add(
        "momens.auth.apple.token-key", () -> Base64.getEncoder().encodeToString(TOKEN_KEY));
    registry.add("momens.auth.apple.jwk-set-uri", () -> appleUri + "/auth/keys");
    registry.add("momens.auth.apple.token-uri", () -> appleUri + "/auth/token");
    registry.add("momens.auth.apple.revoke-uri", () -> appleUri + "/auth/revoke");
  }

  @BeforeEach
  void resetRevocation() {
    revokeStatus = 200;
    onRevoke = () -> {};
    REVOKE_REQUESTS.clear();
    jdbcTemplate.update("DELETE FROM apple_refresh_tokens");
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
    assertThat(appleTokenOf(userId, CLIENT_ID)).isEqualTo("second-refresh");
  }

  @Test
  @DisplayName("동일한 사용자가 앱에서 다시 로그인하더라도 웹에서 발급받은 Apple refresh token은 유지된다")
  void reloginOnOneClientKeepsAppleTokenOfOtherClient() {
    UUID userId = UUID.randomUUID();

    appleRefreshTokenStore.save(userId, APP, "first-app-refresh");
    appleRefreshTokenStore.save(userId, WEB, "web-refresh");
    appleRefreshTokenStore.save(userId, APP, "second-app-refresh");

    assertThat(appleTokenOf(userId, CLIENT_ID)).isEqualTo("second-app-refresh");
    assertThat(appleTokenOf(userId, WEB_CLIENT_ID)).isEqualTo("web-refresh");
  }

  @Test
  @DisplayName(
      "앱에서 가입한 사용자가 웹에서도 동일한 Apple 계정으로 로그인하면 기존 모먼스 계정으로 웹 세션을 발급하고 앱과 웹에서 발급받은 Apple refresh token을 모두 유지한다")
  void webLoginIssuesSessionOfAccountCreatedInApp() throws Exception {
    login("web-sub", codeFor("web-sub", "app-refresh"), "").andExpect(status().isOk());
    UUID userId = userIdOf("web-sub");
    WebLogin webLogin = startWebLogin();

    Cookie[] sessionCookies =
        completeWebLogin(
                webLogin.cookies(),
                codeFor("web-sub", "web-refresh", webLogin.nonce()),
                webLogin.state())
            .andExpect(redirectedUrl("http://localhost:3000/auth/success"))
            .andReturn()
            .getResponse()
            .getCookies();

    assertThat(webLogin.cookies())
        .isNotEmpty()
        .allMatch(cookie -> cookie.getSecure() && "None".equals(cookie.getAttribute("SameSite")));
    mockMvc
        .perform(get("/api/me").cookie(sessionCookies))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.id").value(userId.toString()));
    assertThat(appleTokenOf(userId, CLIENT_ID)).isEqualTo("app-refresh");
    assertThat(appleTokenOf(userId, WEB_CLIENT_ID)).isEqualTo("web-refresh");
  }

  @Test
  @DisplayName("Origin이 null인 Apple 인증 결과로도 웹에서 가입할 수 있으며 Apple에서 전달한 이름이 신규 계정에 저장된다")
  void webSignupSavesNameSentByApple() throws Exception {
    WebLogin webLogin = startWebLogin();

    Cookie[] sessionCookies =
        mockMvc
            .perform(
                appleCallback(
                        webLogin.cookies(),
                        codeFor("web-signup-sub", "web-refresh", webLogin.nonce()),
                        webLogin.state())
                    .header("Origin", "null")
                    .param(
                        "user", "{\"name\":{\"firstName\":\"John\",\"lastName\":\"Appleseed\"}}"))
            .andExpect(redirectedUrl("http://localhost:3000/auth/success"))
            .andReturn()
            .getResponse()
            .getCookies();

    mockMvc
        .perform(get("/api/me").cookie(sessionCookies))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.name").value("John Appleseed"));
  }

  @Test
  @DisplayName("다른 로그인 요청의 state 또는 인가 코드가 전달되면 인증을 거부하고 웹 세션을 발급하지 않는다")
  void rejectsStateOrCodeOfAnotherWebLogin() throws Exception {
    WebLogin webLogin = startWebLogin();
    WebLogin otherLogin = startWebLogin();
    String otherCode = codeFor("other-web-sub", "web-refresh", otherLogin.nonce());

    completeWebLogin(webLogin.cookies(), otherCode, otherLogin.state())
        .andExpect(redirectedUrl("http://localhost:3000/auth/failure?error=invalid_state"))
        .andExpect(cookie().doesNotExist("access_token"))
        .andExpect(cookie().doesNotExist("refresh_token"));
    completeWebLogin(webLogin.cookies(), otherCode, webLogin.state())
        .andExpect(redirectedUrl("http://localhost:3000/auth/failure?error=apple_error"))
        .andExpect(cookie().doesNotExist("access_token"))
        .andExpect(cookie().doesNotExist("refresh_token"));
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
        .save(any(), any(), any());

    login("unsaved-sub", codeFor("unsaved-sub", "unsaved-refresh"), "")
        .andExpect(status().isInternalServerError());

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ?",
                Integer.class,
                userIdOf("unsaved-sub")))
        .isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"consent-revoked", "account-deleted"})
  @DisplayName(
      "연결 해제 또는 계정 삭제 알림을 중복 수신하더라도 해당 사용자의 세션 종료와 Apple refresh token 삭제 결과는 동일하며 다른 사용자에게는 영향을 주지 않는다")
  void endsSessionsAndDeletesAppleTokenOfNotifiedUserOnly(String type) throws Exception {
    String sub = type + "-sub";
    String otherSub = type + "-other-sub";
    String refreshToken = loginAndGetRefreshToken(sub);
    String otherRefreshToken = loginAndGetRefreshToken(otherSub);
    String payload = notification(APPLE_KEY, type, sub, Instant.now().plusSeconds(1));

    notifyAccountChange(payload).andExpect(status().isOk());
    notifyAccountChange(payload).andExpect(status().isOk());

    refresh(refreshToken)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_REFRESH_TOKEN_INVALID"));
    assertThat(countAppleTokens(sub)).isZero();
    refresh(otherRefreshToken).andExpect(status().isOk());
    assertThat(countAppleTokens(otherSub)).isEqualTo(1);
  }

  @Test
  @DisplayName("알림 수신이 지연되더라도 알림 발생 전에 로그인한 세션은 토큰 재발급 여부와 관계없이 종료하고 알림 발생 이후 로그인한 세션은 유지한다")
  void lateNotificationKeepsSessionStartedAfterEvent() throws Exception {
    String oldSession = loginAndGetRefreshToken("late-sub");
    jdbcTemplate.update(
        "UPDATE refresh_tokens SET authenticated_at = authenticated_at - INTERVAL '1 hour'"
            + " WHERE user_id = ?",
        userIdOf("late-sub"));
    String refreshedOldSession = refreshTokenOf(refresh(oldSession));
    String newSession = loginAndGetRefreshToken("late-sub");

    notifyAccountChange(
            notification(
                APPLE_KEY, "consent-revoked", "late-sub", Instant.now().minusSeconds(1800)))
        .andExpect(status().isOk());

    refresh(refreshedOldSession).andExpect(status().isUnauthorized());
    refresh(newSession).andExpect(status().isOk());
    assertThat(countAppleTokens("late-sub")).isEqualTo(1);
  }

  @Test
  @DisplayName("서명이 유효하지 않은 알림은 HTTP 401 AUTH_APPLE_TOKEN_INVALID로 거부하고 기존 세션은 유지한다")
  void rejectsNotificationSignedWithAnotherKey() throws Exception {
    String refreshToken = loginAndGetRefreshToken("forged-sub");
    RSAKey otherKey = new RSAKeyGenerator(2048).keyID(APPLE_KEY.getKeyID()).generate();

    notifyAccountChange(
            notification(otherKey, "consent-revoked", "forged-sub", Instant.now().plusSeconds(1)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_APPLE_TOKEN_INVALID"));

    refresh(refreshToken).andExpect(status().isOk());
  }

  @Test
  @DisplayName("이메일 전달 설정 변경 알림, 지원하지 않는 유형의 알림, 연결된 사용자가 없는 알림은 HTTP 200으로 응답하고 기존 세션은 유지한다")
  void acceptsNotificationsThatDoNotEndAnySession() throws Exception {
    String refreshToken = loginAndGetRefreshToken("email-sub");
    Instant eventTime = Instant.now().plusSeconds(1);

    notifyAccountChange(notification(APPLE_KEY, "email-disabled", "email-sub", eventTime))
        .andExpect(status().isOk());
    notifyAccountChange(notification(APPLE_KEY, "unsupported-type", "email-sub", eventTime))
        .andExpect(status().isOk());
    notifyAccountChange(notification(APPLE_KEY, "consent-revoked", "unknown-sub", eventTime))
        .andExpect(status().isOk());

    refresh(refreshToken).andExpect(status().isOk());
  }

  @Test
  @DisplayName("내용을 해석할 수 없는 알림은 HTTP 500으로 응답하고 기존 세션은 유지한다")
  void rejectsUnreadableNotification() throws Exception {
    String refreshToken = loginAndGetRefreshToken("unreadable-sub");
    long eventTime = Instant.now().plusSeconds(1).getEpochSecond();

    notifyAccountChange(
            notification(APPLE_KEY, Map.of("sub", "unreadable-sub", "event_time", eventTime)))
        .andExpect(status().isInternalServerError());

    refresh(refreshToken).andExpect(status().isOk());
  }

  @Test
  @DisplayName("연결 해제 알림 처리와 토큰 재발급이 동시에 진행되더라도 종료 대상 세션에서 새로 발급된 refresh token까지 폐기한다")
  void endsSessionRefreshedDuringNotification() throws Exception {
    String refreshToken = loginAndGetRefreshToken("race-sub");
    String payload =
        notification(APPLE_KEY, "consent-revoked", "race-sub", Instant.now().plusSeconds(1));
    AtomicReference<String> refreshedToken = new AtomicReference<>();

    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<ResultActions> notified =
          new TransactionTemplate(transactionManager)
              .execute(status -> {
                refreshedToken.set(mobileAuthService.refresh(refreshToken).refreshToken());
                status.flush();
                Future<ResultActions> submitted =
                    executor.submit(() -> notifyAccountChange(payload));
                awaitLockWaiter();
                return submitted;
              });
      notified.get(10, TimeUnit.SECONDS).andExpect(status().isOk());
    }

    refresh(refreshedToken.get()).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("탈퇴한 사용자가 앱과 웹에서 발급받은 Apple 토큰만 각각의 client ID로 폐기하고 DB에서 지운다")
  void revokesTokensOfDeletedAccountOnlyWithIssuingClientId() throws Exception {
    UUID deleted = loginAndGetUserId("deleted-sub", "deleted-app-refresh");
    appleRefreshTokenStore.save(deleted, WEB, "deleted-web-refresh");
    UUID active = loginAndGetUserId("active-sub", "active-refresh");

    accountDeletion.delete(deleted, Set.of());
    assertThat(REVOKE_REQUESTS).isEmpty();
    appleTokenRevocationService.revokeDue();

    assertThat(REVOKE_REQUESTS)
        .satisfiesExactlyInAnyOrder(
            request ->
                assertThat(request)
                    .contains("client_id=" + CLIENT_ID + "&", "token=deleted-app-refresh&"),
            request ->
                assertThat(request)
                    .contains("client_id=" + WEB_CLIENT_ID + "&", "token=deleted-web-refresh&"));
    assertThat(countAppleTokens(deleted)).isZero();
    assertThat(countAppleTokens(active)).isOne();
  }

  @Test
  @DisplayName("Apple이 폐기 요청을 처리하지 못해도 탈퇴는 완료되고, 재시도 시각이 지나면 다시 요청한다")
  void retriesFailedRevocation() throws Exception {
    UUID userId = loginAndGetUserId("retry-sub", "retry-refresh");
    revokeStatus = 503;

    accountDeletion.delete(userId, Set.of());
    appleTokenRevocationService.revokeDue();
    appleTokenRevocationService.revokeDue();

    assertThat(userService.isDeleted(userId)).isTrue();
    assertThat(REVOKE_REQUESTS).hasSize(1);
    assertThat(countAppleTokens(userId)).isOne();

    revokeStatus = 200;
    makeRevocationDue(userId, Duration.ofMinutes(1));
    appleTokenRevocationService.revokeDue();

    assertThat(REVOKE_REQUESTS).hasSize(2);
    assertThat(countAppleTokens(userId)).isZero();
  }

  @Test
  @DisplayName("재시도 간격은 탈퇴한 뒤 지난 시간만큼 늘어나고 6시간을 넘지 않는다")
  void retryDelayGrowsUpToSixHours() throws Exception {
    UUID userId = loginAndGetUserId("delay-sub", "delay-refresh");
    revokeStatus = 503;
    accountDeletion.delete(userId, Set.of());

    makeRevocationDue(userId, Duration.ofMinutes(10));
    appleTokenRevocationService.revokeDue();
    assertThat(nextRevocationAt(userId))
        .isCloseTo(Instant.now().plus(Duration.ofMinutes(10)), within(1, ChronoUnit.MINUTES));

    makeRevocationDue(userId, Duration.ofDays(29));
    appleTokenRevocationService.revokeDue();
    assertThat(nextRevocationAt(userId))
        .isCloseTo(Instant.now().plus(Duration.ofHours(6)), within(1, ChronoUnit.MINUTES));
  }

  @ParameterizedTest
  @ValueSource(ints = {200, 503})
  @DisplayName("폐기를 요청하는 사이에 토큰이 교체되면 결과와 관계없이 새 토큰을 남기고 바로 폐기한다")
  void revokesTokenReplacedDuringRevocation(int firstStatus) throws Exception {
    String sub = "replaced-sub-" + firstStatus;
    UUID userId = loginAndGetUserId(sub, "old-refresh");
    accountDeletion.delete(userId, Set.of());
    revokeStatus = firstStatus;
    onRevoke = () -> appleRefreshTokenStore.save(userId, APP, "new-refresh");

    appleTokenRevocationService.revokeDue();
    assertThat(countAppleTokens(userId)).isOne();

    revokeStatus = 200;
    onRevoke = () -> {};
    appleTokenRevocationService.revokeDue();

    assertThat(REVOKE_REQUESTS).hasSize(2);
    assertThat(REVOKE_REQUESTS.getLast()).contains("token=new-refresh");
    assertThat(countAppleTokens(userId)).isZero();
  }

  @Test
  @DisplayName("탈퇴한 지 30일이 지나도 폐기하지 못하면 토큰을 지운다")
  void abandonsRevocationAfterThirtyDays() throws Exception {
    UUID userId = loginAndGetUserId("abandoned-sub", "abandoned-refresh");
    revokeStatus = 400;
    accountDeletion.delete(userId, Set.of());

    makeRevocationDue(userId, Duration.ofDays(29));
    appleTokenRevocationService.revokeDue();
    assertThat(countAppleTokens(userId)).isOne();

    makeRevocationDue(userId, Duration.ofDays(30));
    appleTokenRevocationService.revokeDue();
    assertThat(countAppleTokens(userId)).isZero();
  }

  @Test
  @DisplayName("복호화할 수 없는 토큰이 있어도 다른 토큰은 폐기한다")
  void undecryptableTokenDoesNotBlockOthers() throws Exception {
    UUID broken = loginAndGetUserId("broken-sub", "broken-refresh");
    UUID healthy = loginAndGetUserId("healthy-sub", "healthy-refresh");
    accountDeletion.delete(broken, Set.of());
    accountDeletion.delete(healthy, Set.of());
    jdbcTemplate.update(
        "UPDATE apple_refresh_tokens SET refresh_token_enc = ? WHERE user_id = ?",
        new byte[64],
        broken);

    appleTokenRevocationService.revokeDue();

    assertThat(countAppleTokens(broken)).isOne();
    assertThat(countAppleTokens(healthy)).isZero();
  }

  @Test
  @DisplayName("Apple 로그인 중에 탈퇴가 끝나면 로그인을 거부하고 새로 받은 Apple 토큰도 폐기한다")
  void revokesTokenSavedAfterDeletion() throws Exception {
    UUID userId = loginAndGetUserId("overlap-sub", "old-refresh");
    doAnswer(
            invocation -> {
              UserProfile user = (UserProfile) invocation.callRealMethod();
              accountDeletion.delete(user.id(), Set.of());
              appleTokenRevocationService.revokeDue();
              return user;
            })
        .when(userService)
        .findOrCreateByIdentity(eq(IdentityProvider.APPLE), eq("overlap-sub"), any(), any(), any());

    login("overlap-sub", codeFor("overlap-sub", "new-refresh"), "")
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_ACCOUNT_DELETED"));
    appleTokenRevocationService.revokeDue();

    assertThat(REVOKE_REQUESTS).hasSize(2);
    assertThat(REVOKE_REQUESTS.getLast()).contains("token=new-refresh");
    assertThat(countAppleTokens(userId)).isZero();
  }

  private UUID loginAndGetUserId(String sub, String appleRefreshToken) throws Exception {
    login(sub, codeFor(sub, appleRefreshToken), "").andExpect(status().isOk());
    return userIdOf(sub);
  }

  private void makeRevocationDue(UUID userId, Duration sinceRequested) {
    jdbcTemplate.update(
        "UPDATE apple_refresh_tokens SET next_revocation_at = NOW() - INTERVAL '1 second',"
            + " revocation_requested_at = NOW() - make_interval(secs => ?) WHERE user_id = ?",
        (double) sinceRequested.toSeconds(),
        userId);
  }

  private Instant nextRevocationAt(UUID userId) {
    return jdbcTemplate
        .queryForObject(
            "SELECT next_revocation_at FROM apple_refresh_tokens WHERE user_id = ?",
            Timestamp.class,
            userId)
        .toInstant();
  }

  private void awaitLockWaiter() {
    await()
        .pollInSameThread()
        .atMost(Duration.ofSeconds(5))
        .until(() ->
            jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM pg_locks waiter WHERE NOT waiter.granted"
                    + " AND pg_backend_pid() = ANY (pg_blocking_pids(waiter.pid)))",
                Boolean.class));
  }

  private String loginAndGetRefreshToken(String sub) throws Exception {
    return refreshTokenOf(login(sub, codeFor(sub, "apple-refresh"), ""));
  }

  private static String refreshTokenOf(ResultActions result) throws Exception {
    return JsonPath.read(
        result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
        "$.refresh_token");
  }

  private ResultActions refresh(String refreshToken) throws Exception {
    return mockMvc.perform(
        post("/api/auth/refresh")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"refresh_token\":\"%s\"}".formatted(refreshToken)));
  }

  private ResultActions notifyAccountChange(String payload) throws Exception {
    return mockMvc.perform(
        post("/api/auth/apple/notifications")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"payload\":\"%s\"}".formatted(payload)));
  }

  private String appleTokenOf(UUID userId, String clientId) {
    byte[] encrypted =
        jdbcTemplate.queryForObject(
            "SELECT refresh_token_enc FROM apple_refresh_tokens WHERE user_id = ? AND client_id = ?",
            byte[].class,
            userId,
            clientId);
    byte[] decrypted =
        AesGcmBytesEncryptor.withSecretKey(new SecretKeySpec(TOKEN_KEY, "AES"))
            .build()
            .decrypt(encrypted);
    return new String(decrypted, StandardCharsets.UTF_8);
  }

  private Integer countAppleTokens(String sub) {
    return countAppleTokens(userIdOf(sub));
  }

  private Integer countAppleTokens(UUID userId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM apple_refresh_tokens WHERE user_id = ?", Integer.class, userId);
  }

  private ResultActions login(String sub, String code, String name) throws Exception {
    return mockMvc.perform(
        post("/api/auth/apple/token")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"identity_token":"%s","authorization_code":"%s","nonce":"%s","name":"%s"}\
                """
                    .formatted(idToken(CLIENT_ID, sub, NONCE_SHA256), code, NONCE, name)));
  }

  private WebLogin startWebLogin() throws Exception {
    MockHttpServletResponse response =
        mockMvc
            .perform(get("/api/auth/apple/login"))
            .andExpect(status().isFound())
            .andReturn()
            .getResponse();
    MultiValueMap<String, String> authorization =
        UriComponentsBuilder.fromUriString(response.getRedirectedUrl()).build().getQueryParams();
    return new WebLogin(
        response.getCookies(), authorization.getFirst("state"), authorization.getFirst("nonce"));
  }

  private ResultActions completeWebLogin(Cookie[] cookies, String code, String state)
      throws Exception {
    return mockMvc.perform(
        appleCallback(cookies, code, state).header("Origin", "https://appleid.apple.com"));
  }

  private static MockHttpServletRequestBuilder appleCallback(
      Cookie[] cookies, String code, String state) {
    return post("/api/auth/apple/callback")
        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .param("code", code)
        .param("state", state)
        .cookie(cookies);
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

  private static String codeFor(String sub, String refreshToken, String nonce) {
    return codeFor(sub, refreshToken) + ":" + nonce;
  }

  private static String emailOf(String sub) {
    return sub + "@example.com";
  }

  private static void exchangeCode(HttpExchange exchange) throws IOException {
    String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    Map<String, String> parameters =
        Arrays.stream(form.split("&"))
            .map(parameter -> parameter.split("=", 2))
            .collect(
                Collectors.toMap(
                    parameter -> parameter[0],
                    parameter -> URLDecoder.decode(parameter[1], StandardCharsets.UTF_8)));
    String[] code = parameters.get("code").split(":");
    String nonce = code.length > 2 ? code[2] : null;
    respond(
        exchange,
        """
        {"access_token":"access","refresh_token":"%s","id_token":"%s"}\
        """
            .formatted(code[1], idToken(parameters.get("client_id"), code[0], nonce)));
  }

  private static void revokeToken(HttpExchange exchange) throws IOException {
    REVOKE_REQUESTS.add(
        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    onRevoke.run();
    exchange.sendResponseHeaders(revokeStatus, -1);
    exchange.close();
  }

  private static String idToken(String clientId, String sub, String nonce) {
    Instant now = Instant.now();
    return sign(
        APPLE_KEY,
        new JWTClaimsSet.Builder()
            .issuer("https://appleid.apple.com")
            .audience(clientId)
            .subject(sub)
            .claim("email", emailOf(sub))
            .claim("email_verified", true)
            .claim("nonce", nonce)
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(600)))
            .build());
  }

  private static String notification(RSAKey key, String type, String sub, Instant eventTime) {
    return notification(
        key, Map.of("type", type, "sub", sub, "event_time", eventTime.getEpochSecond()));
  }

  private static String notification(RSAKey key, Map<String, Object> events) {
    return sign(
        key,
        new JWTClaimsSet.Builder()
            .issuer("https://appleid.apple.com")
            .audience(CLIENT_ID)
            .issueTime(new Date())
            .claim("events", events)
            .build());
  }

  private static String sign(RSAKey key, JWTClaimsSet claims) {
    try {
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
      jwt.sign(new RSASSASigner(key));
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

  private record WebLogin(Cookie[] cookies, String state, String nonce) {}
}
