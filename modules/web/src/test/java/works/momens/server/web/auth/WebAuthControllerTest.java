package works.momens.server.web.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.config.annotation.ApiVersionConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.WebAuthCookieUpdate;
import works.momens.server.auth.WebAuthRedirect;
import works.momens.server.auth.WebAuthRefreshFailedException;
import works.momens.server.auth.WebAuthSession;
import works.momens.server.common.api.BusinessException;

/**
 * 웹 인증 HTTP 표면 검증.
 *
 * <p>쿠키 속성·리다이렉트 대상·실패 코드 매핑은 auth가 소유하므로({@code WebAuthSessionImplTest}) 여기서는 받은 결과를 응답 헤더와 상태 코드로
 * 옮기는 부분만 확인합니다.
 */
@WebMvcTest(WebAuthController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({
  WebAuthControllerTest.ApiVersionTestConfig.class,
  WebAuthControllerTest.BusinessExceptionTestAdvice.class
})
class WebAuthControllerTest {

  private static final String API_VERSION_HEADER = "API-Version";
  private static final String API_VERSION = "1";
  private static final String SUCCESS_URI = "http://localhost:3000/auth/success";

  @Autowired private MockMvc mockMvc;
  @MockitoBean private WebAuthSession webAuthSession;

  @Test
  @DisplayName("로그인 시작은 받은 쿠키 헤더를 붙이고 consent URL로 리다이렉트한다")
  void googleLoginAppliesCookiesAndRedirects() throws Exception {
    when(webAuthSession.startGoogleLogin(null))
        .thenReturn(
            new WebAuthRedirect(
                List.of("oauth_state=state-xyz; Path=/api/auth/google/callback; HttpOnly"),
                "https://accounts.google.com/o/oauth2/v2/auth?state=state-xyz"));

    MvcResult result =
        mockMvc
            .perform(get("/api/auth/google/login").header(API_VERSION_HEADER, API_VERSION))
            .andExpect(status().isFound())
            .andExpect(
                redirectedUrl("https://accounts.google.com/o/oauth2/v2/auth?state=state-xyz"))
            .andReturn();

    assertThat(result.getResponse().getHeaders("Set-Cookie"))
        .containsExactly("oauth_state=state-xyz; Path=/api/auth/google/callback; HttpOnly");
  }

  @Test
  @DisplayName("로그인 시작은 prompt 파라미터를 auth로 넘긴다")
  void googleLoginPassesPromptToAuth() throws Exception {
    when(webAuthSession.startGoogleLogin("select_account"))
        .thenReturn(
            new WebAuthRedirect(
                List.of(), "https://accounts.google.com/o/oauth2/v2/auth?prompt=select_account"));

    mockMvc
        .perform(
            get("/api/auth/google/login")
                .header(API_VERSION_HEADER, API_VERSION)
                .param("prompt", "select_account"))
        .andExpect(status().isFound())
        .andExpect(
            redirectedUrl("https://accounts.google.com/o/oauth2/v2/auth?prompt=select_account"));
  }

  @Test
  @DisplayName("콜백은 요청을 auth로 넘기고 받은 결과를 응답에 그대로 옮긴다")
  void googleCallbackPassesRequestCookiesToAuthAndAppliesResult() throws Exception {
    when(webAuthSession.completeGoogleLogin(any(), eq("auth-code"), eq("state-xyz")))
        .thenReturn(
            new WebAuthRedirect(List.of("access_token=access-jwt; Path=/; HttpOnly"), SUCCESS_URI));

    MvcResult result =
        mockMvc
            .perform(
                get("/api/auth/google/callback")
                    .header(API_VERSION_HEADER, API_VERSION)
                    .param("code", "auth-code")
                    .param("state", "state-xyz")
                    .cookie(new Cookie("oauth_state", "state-xyz")))
            .andExpect(status().isFound())
            .andExpect(redirectedUrl(SUCCESS_URI))
            .andReturn();

    assertThat(result.getResponse().getHeaders("Set-Cookie"))
        .containsExactly("access_token=access-jwt; Path=/; HttpOnly");
  }

  @Test
  @DisplayName("Apple 인증 결과에 포함된 code, state, user, error를 누락하거나 변경하지 않고 인증 처리에 전달한다")
  void appleCallbackPassesFormFieldsToAuth() throws Exception {
    when(webAuthSession.completeAppleLogin(
            any(), eq("auth-code"), eq("state-xyz"), eq("user-json"), eq("error-code")))
        .thenReturn(new WebAuthRedirect(List.of(), SUCCESS_URI));

    mockMvc
        .perform(
            post("/api/auth/apple/callback")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .header(API_VERSION_HEADER, API_VERSION)
                .param("code", "auth-code")
                .param("state", "state-xyz")
                .param("user", "user-json")
                .param("error", "error-code"))
        .andExpect(redirectedUrl(SUCCESS_URI));
  }

  @Test
  @DisplayName("세션 갱신은 받은 쿠키 헤더를 붙이고 204로 응답한다")
  void webRefreshAppliesCookiesAndReturns204() throws Exception {
    when(webAuthSession.refresh(any()))
        .thenReturn(
            new WebAuthCookieUpdate(
                List.of(
                    "access_token=new-access-jwt; Path=/; HttpOnly",
                    "refresh_token=new-refresh-token; Path=/api/auth; HttpOnly")));

    MvcResult result =
        mockMvc
            .perform(
                post("/api/auth/web/refresh")
                    .header(API_VERSION_HEADER, API_VERSION)
                    .cookie(new Cookie("refresh_token", "old-web-refresh")))
            .andExpect(status().isNoContent())
            .andReturn();

    assertThat(result.getResponse().getHeaders("Set-Cookie"))
        .containsExactly(
            "access_token=new-access-jwt; Path=/; HttpOnly",
            "refresh_token=new-refresh-token; Path=/api/auth; HttpOnly");
  }

  @Test
  @DisplayName("세션 갱신이 실패하면 받은 쿠키 삭제 헤더를 붙인 채 예외를 다시 던진다")
  void webRefreshFailureAppliesClearCookiesAndRethrows() throws Exception {
    WebAuthRefreshFailedException failure =
        new WebAuthRefreshFailedException(
            new BusinessException(AuthErrorCode.AUTH_REFRESH_TOKEN_INVALID),
            new WebAuthCookieUpdate(
                List.of(
                    "access_token=; Path=/; Max-Age=0; HttpOnly",
                    "refresh_token=; Path=/api/auth; Max-Age=0; HttpOnly")));
    when(webAuthSession.refresh(any())).thenThrow(failure);

    MvcResult result =
        mockMvc
            .perform(
                post("/api/auth/web/refresh")
                    .header(API_VERSION_HEADER, API_VERSION)
                    .cookie(new Cookie("refresh_token", "used-web-refresh")))
            .andReturn();

    assertThat(result.getResponse().getStatus()).isEqualTo(401);
    assertThat(result.getResponse().getHeaders("Set-Cookie"))
        .anyMatch(
            c -> c.startsWith("access_token=") && c.contains("Path=/;") && c.contains("Max-Age=0"))
        .anyMatch(c ->
            c.startsWith("refresh_token=")
                && c.contains("Path=/api/auth;")
                && c.contains("Max-Age=0"))
        .hasSize(2);
  }

  @Test
  @DisplayName("로그아웃은 두 쿠키 만료 헤더를 붙이고 204로 응답한다")
  void webLogoutAppliesCookiesAndReturns204() throws Exception {
    when(webAuthSession.logout(any()))
        .thenReturn(
            new WebAuthCookieUpdate(
                List.of(
                    "access_token=; Path=/; Max-Age=0; HttpOnly",
                    "refresh_token=; Path=/api/auth; Max-Age=0; HttpOnly")));

    MvcResult result =
        mockMvc
            .perform(post("/api/auth/web/logout").header(API_VERSION_HEADER, API_VERSION))
            .andExpect(status().isNoContent())
            .andReturn();

    verify(webAuthSession).logout(any());
    assertThat(result.getResponse().getHeaders("Set-Cookie"))
        .anyMatch(
            c -> c.startsWith("access_token=") && c.contains("Path=/;") && c.contains("Max-Age=0"))
        .anyMatch(c ->
            c.startsWith("refresh_token=")
                && c.contains("Path=/api/auth;")
                && c.contains("Max-Age=0"))
        .hasSize(2);
  }

  /** 전역 핸들러는 app에 있어 이 슬라이스에 없으므로, 다시 던진 예외가 응답이 되는 경로만 흉내 냅니다. */
  @RestControllerAdvice
  static class BusinessExceptionTestAdvice {

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<Void> handle(BusinessException e) {
      return ResponseEntity.status(e.getErrorCode().status()).build();
    }
  }

  @TestConfiguration
  static class ApiVersionTestConfig implements WebMvcConfigurer {

    @Override
    public void configureApiVersioning(ApiVersionConfigurer configurer) {
      configurer
          .useRequestHeader(API_VERSION_HEADER)
          .addSupportedVersions(API_VERSION)
          .setVersionRequired(false);
    }
  }
}
