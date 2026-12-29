package works.momens.server.support.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import works.momens.server.accountdeletion.AccountDeletion;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

/**
 * SecurityFilterChain(MOM-8) 실배선 통합테스트.
 *
 * <p>auth가 발급한 HS256 access로 보호 엔드포인트(`/api/me`)가 실제로 인증되고 `Principal.name=userId` seam이 동작하는지,
 * 미인증/위조/만료 요청이 규격대로 401(인증정보 없음=AUTH_UNAUTHORIZED, 토큰 검증 실패=AUTH_INVALID_TOKEN)을 내는지 확인합니다.
 *
 * <p>토큰은 auth의 public testFixtures({@link AccessTokenTestFactory})로 만들어 모듈 경계를 지킵니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SecurityIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final String API_VERSION_HEADER = "API-Version";
  private static final String API_VERSION = "1";

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenTestFactory accessTokens;
  @Autowired private AccountDeletion accountDeletion;
  @Autowired private UserService userService;

  @Test
  @DisplayName("유효한 Bearer access token이면 프로필을 응답한다")
  void returnsProfileWhenAccessTokenValid() throws Exception {
    UserProfile user = userService.findOrCreate("auth-it@momens.works", "홍길동", null);
    String token = accessTokens.issueAccessToken(user.id());

    mockMvc
        .perform(get("/api/me").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.id").value(user.id().toString()));
  }

  @Test
  @DisplayName("access_token 쿠키의 유효한 토큰이면 프로필을 응답한다")
  void returnsProfileWhenAccessTokenInCookie() throws Exception {
    UserProfile user = userService.findOrCreate("auth-it-web@momens.works", "홍길동", null);
    String token = accessTokens.issueAccessToken(user.id());

    mockMvc
        .perform(get("/api/me").cookie(new Cookie("access_token", token)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.id").value(user.id().toString()));
  }

  @Test
  @DisplayName("토큰이 없으면 401 AUTH_UNAUTHORIZED로 응답한다")
  void returnsStandardUnauthorizedWhenNoToken() throws Exception {
    mockMvc
        .perform(get("/api/me"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_UNAUTHORIZED"));
  }

  @Test
  @DisplayName("형식이 잘못된 토큰이면 401 AUTH_INVALID_TOKEN으로 응답한다")
  void returnsInvalidTokenWhenMalformed() throws Exception {
    mockMvc
        .perform(get("/api/me").header("Authorization", "Bearer not-a-jwt"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_INVALID_TOKEN"));
  }

  @Test
  @DisplayName("서명이 위조된 토큰이면 401 AUTH_INVALID_TOKEN으로 응답한다")
  void returnsInvalidTokenWhenSignatureForged() throws Exception {
    String forged = tamperSignature(accessTokens.issueAccessToken(UUID.randomUUID()));

    mockMvc
        .perform(get("/api/me").header("Authorization", "Bearer " + forged))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_INVALID_TOKEN"));
  }

  @Test
  @DisplayName("만료된 토큰이면 401 AUTH_INVALID_TOKEN으로 응답한다")
  void returnsInvalidTokenWhenExpired() throws Exception {
    String expired = accessTokens.issueExpiredAccessToken(UUID.randomUUID());

    mockMvc
        .perform(get("/api/me").header("Authorization", "Bearer " + expired))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_INVALID_TOKEN"));
  }

  @Test
  @DisplayName("탈퇴하기 전에 발급한 access token은 헤더와 쿠키 모두 401 AUTH_ACCOUNT_DELETED로 응답한다")
  void rejectsAccessTokenOfDeletedAccount() throws Exception {
    UUID userId = userService.findOrCreate("auth-it-deleted@momens.works", "홍길동", null).id();
    String token = accessTokens.issueAccessToken(userId);
    accountDeletion.delete(userId, Set.of());

    mockMvc
        .perform(get("/api/me").header("Authorization", "Bearer " + token))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_ACCOUNT_DELETED"));
    mockMvc
        .perform(get("/api/me").cookie(new Cookie("access_token", token)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_ACCOUNT_DELETED"));
  }

  @Test
  @DisplayName("탈퇴한 사용자의 refresh token으로 갱신하면 401 AUTH_ACCOUNT_DELETED로 응답하고 웹은 두 쿠키를 지운다")
  void rejectsRefreshOfDeletedAccount() throws Exception {
    UUID userId =
        userService.findOrCreate("auth-it-deleted-refresh@momens.works", "홍길동", null).id();
    String mobileToken = accessTokens.issueMobileRefreshToken(userId);
    String webToken = accessTokens.issueWebRefreshToken(userId);
    accountDeletion.delete(userId, Set.of());

    mockMvc
        .perform(
            post("/api/auth/refresh")
                .header(API_VERSION_HEADER, API_VERSION)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refresh_token\":\"" + mobileToken + "\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_ACCOUNT_DELETED"));
    mockMvc
        .perform(
            post("/api/auth/web/refresh")
                .header(API_VERSION_HEADER, API_VERSION)
                .cookie(new Cookie("refresh_token", webToken)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_ACCOUNT_DELETED"))
        .andExpect(cookie().maxAge("access_token", 0))
        .andExpect(cookie().maxAge("refresh_token", 0));
  }

  @Test
  @DisplayName("앱 업데이트 확인은 토큰 없이도 200으로 응답한다")
  void appUpdateIsPermitAllWithoutToken() throws Exception {
    mockMvc
        .perform(
            get("/api/mobile/app-update")
                .header(API_VERSION_HEADER, API_VERSION)
                .param("platform", "android")
                .param("app_version", "1.0.0"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.update_required").value(false));
  }

  @Test
  @DisplayName("모바일 refresh는 토큰 없이 컨트롤러까지 도달해 AUTH_REFRESH_TOKEN_INVALID로 응답한다")
  void mobileRefreshIsPermitAllAndReachesController() throws Exception {
    mockMvc
        .perform(
            post("/api/auth/refresh")
                .header(API_VERSION_HEADER, API_VERSION)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refresh_token\":\"unknown-refresh-token\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_REFRESH_TOKEN_INVALID"));
  }

  @Test
  @DisplayName("웹 refresh는 refresh 쿠키가 유효하지 않으면 401 AUTH_REFRESH_TOKEN_INVALID로 응답하고 두 쿠키를 지운다")
  void webRefreshIsPermitAllAndReturnsStandardErrorWhenRefreshCookieInvalid() throws Exception {
    mockMvc
        .perform(
            post("/api/auth/web/refresh")
                .header(API_VERSION_HEADER, API_VERSION)
                .cookie(new Cookie("refresh_token", "unknown-refresh-token")))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_REFRESH_TOKEN_INVALID"))
        .andExpect(cookie().maxAge("access_token", 0))
        .andExpect(cookie().path("access_token", "/"))
        .andExpect(cookie().maxAge("refresh_token", 0))
        .andExpect(cookie().path("refresh_token", "/api/auth"));
  }

  @Test
  @DisplayName("웹 refresh는 refresh 쿠키가 없으면 401 AUTH_REFRESH_TOKEN_INVALID로 응답한다")
  void webRefreshReturnsStandardErrorWhenNoRefreshCookie() throws Exception {
    // 지울 쿠키가 없고, 늦게 도착하면 다른 탭의 새 로그인 쿠키를 지울 수 있어 삭제 헤더를 싣지 않습니다.
    mockMvc
        .perform(post("/api/auth/web/refresh").header(API_VERSION_HEADER, API_VERSION))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_REFRESH_TOKEN_INVALID"))
        .andExpect(header().doesNotExist("Set-Cookie"));
  }

  @Test
  @DisplayName("이미 회전한 웹 refresh 쿠키를 다시 쓰면 401과 함께 두 쿠키를 지우고 회전된 세션도 폐기한다")
  void reusingRotatedWebRefreshCookieClearsCookiesAndRevokesRotatedSession() throws Exception {
    UserProfile user = userService.findOrCreate("auth-it-web-reuse@momens.works", "홍길동", null);
    String used = accessTokens.issueWebRefreshToken(user.id());

    String rotated =
        mockMvc
            .perform(
                post("/api/auth/web/refresh")
                    .header(API_VERSION_HEADER, API_VERSION)
                    .cookie(new Cookie("refresh_token", used)))
            .andExpect(status().isNoContent())
            .andReturn()
            .getResponse()
            .getCookie("refresh_token")
            .getValue();

    mockMvc
        .perform(
            post("/api/auth/web/refresh")
                .header(API_VERSION_HEADER, API_VERSION)
                .cookie(new Cookie("refresh_token", used)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_REFRESH_TOKEN_INVALID"))
        .andExpect(cookie().maxAge("access_token", 0))
        .andExpect(cookie().maxAge("refresh_token", 0));

    mockMvc
        .perform(
            post("/api/auth/web/refresh")
                .header(API_VERSION_HEADER, API_VERSION)
                .cookie(new Cookie("refresh_token", rotated)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_REFRESH_TOKEN_INVALID"));
  }

  @Test
  @DisplayName("웹 logout은 refresh 쿠키가 없어도 204로 응답한다")
  void webLogoutIsPermitAllAndReturns204WhenNoRefreshCookie() throws Exception {
    mockMvc
        .perform(post("/api/auth/web/logout").header(API_VERSION_HEADER, API_VERSION))
        .andExpect(status().isNoContent());
  }

  @Test
  @DisplayName("웹 인증 엔드포인트는 만료된 Bearer 헤더를 무시하고 컨트롤러까지 도달한다")
  void webEndpointsIgnoreStaleBearerHeaderAndReachController() throws Exception {
    // 만료된 Authorization 헤더가 붙어도 웹 쿠키 경로가 자원서버보다 먼저 매칭돼 컨트롤러까지 도달해야 합니다.
    String expired = accessTokens.issueExpiredAccessToken(UUID.randomUUID());

    mockMvc
        .perform(
            post("/api/auth/web/refresh")
                .header("Authorization", "Bearer " + expired)
                .header(API_VERSION_HEADER, API_VERSION)
                .cookie(new Cookie("refresh_token", "unknown-refresh-token")))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_REFRESH_TOKEN_INVALID"));

    mockMvc
        .perform(
            post("/api/auth/web/logout")
                .header("Authorization", "Bearer " + expired)
                .header(API_VERSION_HEADER, API_VERSION))
        .andExpect(status().isNoContent());
  }

  @Test
  @DisplayName("모바일 refresh는 만료된 Bearer 헤더를 무시하고 컨트롤러까지 도달한다")
  void mobileRefreshIgnoresStaleBearerHeaderAndReachesController() throws Exception {
    String expired = accessTokens.issueExpiredAccessToken(UUID.randomUUID());

    mockMvc
        .perform(
            post("/api/auth/refresh")
                .header("Authorization", "Bearer " + expired)
                .header(API_VERSION_HEADER, API_VERSION)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refresh_token\":\"unknown-refresh-token\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_REFRESH_TOKEN_INVALID"));
  }

  @Test
  @DisplayName("허용된 origin의 preflight에는 CORS 헤더를 응답한다")
  void preflightFromAllowedOriginEchoesCorsHeaders() throws Exception {
    // 허용된 웹 origin의 preflight(OPTIONS)는 자원서버보다 먼저 CORS 필터가 처리해 헤더를 echo 합니다.
    mockMvc
        .perform(
            options("/api/me")
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "GET"))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
        .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
  }

  @Test
  @DisplayName("허용되지 않은 origin의 preflight는 403으로 거부한다")
  void preflightFromDisallowedOriginIsRejected() throws Exception {
    mockMvc
        .perform(
            options("/api/me")
                .header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "GET"))
        .andExpect(status().isForbidden())
        .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
  }

  @Test
  @DisplayName("공개 체인의 preflight에도 CORS 헤더를 응답한다")
  void preflightOnPublicChainEchoesCorsHeaders() throws Exception {
    // 공개 체인(/api/auth/web/*)에도 CORS를 얹었으므로, 인증 전에 preflight(OPTIONS)가 처리돼 헤더를 echo 합니다.
    mockMvc
        .perform(
            options("/api/auth/web/refresh")
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "POST"))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
        .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
  }

  @Test
  @DisplayName("허용된 origin의 인증 요청은 인증을 유지하고 CORS 헤더를 추가한다")
  void actualRequestFromAllowedOriginKeepsAuthAndAddsCorsHeader() throws Exception {
    UserProfile user = userService.findOrCreate("auth-it-cors@momens.works", "홍길동", null);
    String token = accessTokens.issueAccessToken(user.id());

    mockMvc
        .perform(
            get("/api/me")
                .header("Origin", "http://localhost:3000")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
        .andExpect(jsonPath("$.user.id").value(user.id().toString()));
  }

  /**
   * 서명 세그먼트의 <b>첫</b> 문자를 바꿔 구조는 유효하나 서명이 어긋난 토큰을 만듭니다.
   *
   * <p>마지막 문자는 32바이트 HS256 서명에서 유효 비트가 4개뿐(2비트 미사용)이라 같은 상위 4비트 문자로 바꾸면 디코딩된 서명이 그대로일 수 있습니다. 6비트가
   * 모두 유효한 첫 문자를 바꿔 변조가 항상 반영되게 합니다.
   */
  private static String tamperSignature(String jwt) {
    int signatureStart = jwt.lastIndexOf('.') + 1;
    char first = jwt.charAt(signatureStart);
    char replacement = (first == 'A') ? 'B' : 'A';
    return jwt.substring(0, signatureStart) + replacement + jwt.substring(signatureStart + 1);
  }
}
