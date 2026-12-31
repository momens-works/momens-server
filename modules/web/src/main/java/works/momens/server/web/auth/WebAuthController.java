package works.momens.server.web.auth;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import works.momens.server.auth.WebAuthCookieUpdate;
import works.momens.server.auth.WebAuthRedirect;
import works.momens.server.auth.WebAuthRefreshFailedException;
import works.momens.server.auth.WebAuthSession;

/**
 * 웹 Google 로그인과 Apple 로그인을 위한 엔드포인트입니다. 인가 코드 교환과 인증 결과 검증은 서버에서 담당합니다.
 *
 * <p>쿠키 속성·리다이렉트 대상·실패 코드 매핑은 auth가 소유하고({@link WebAuthSession}), 이 컨트롤러는 받은 결과를 응답으로 옮기기만 합니다.
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
class WebAuthController implements WebAuthControllerDocs {

  private final WebAuthSession webAuthSession;

  @Override
  @GetMapping(path = "/google/login", version = "1")
  public void googleLogin(
      @RequestParam(name = "prompt", required = false) String prompt,
      @Parameter(hidden = true) HttpServletResponse response)
      throws IOException {
    redirect(webAuthSession.startGoogleLogin(prompt), response);
  }

  @Override
  @GetMapping(path = "/google/callback", version = "1")
  public void googleCallback(
      @RequestParam(name = "code", required = false) String code,
      @RequestParam(name = "state", required = false) String state,
      @Parameter(hidden = true) HttpServletRequest request,
      @Parameter(hidden = true) HttpServletResponse response)
      throws IOException {
    redirect(webAuthSession.completeGoogleLogin(request, code, state), response);
  }

  @Override
  @GetMapping(path = "/apple/login", version = "1")
  public void appleLogin(@Parameter(hidden = true) HttpServletResponse response)
      throws IOException {
    redirect(webAuthSession.startAppleLogin(), response);
  }

  @Override
  @PostMapping(
      path = "/apple/callback",
      version = "1",
      consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
  public void appleCallback(
      @RequestParam(name = "code", required = false) String code,
      @RequestParam(name = "state", required = false) String state,
      @RequestParam(name = "user", required = false) String user,
      @RequestParam(name = "error", required = false) String error,
      @Parameter(hidden = true) HttpServletRequest request,
      @Parameter(hidden = true) HttpServletResponse response)
      throws IOException {
    redirect(webAuthSession.completeAppleLogin(request, code, state, user, error), response);
  }

  @Override
  @PostMapping(path = "/web/refresh", version = "1")
  public ResponseEntity<Void> webRefresh(
      @Parameter(hidden = true) HttpServletRequest request,
      @Parameter(hidden = true) HttpServletResponse response) {
    try {
      return noContent(webAuthSession.refresh(request));
    } catch (WebAuthRefreshFailedException e) {
      // 에러 body는 전역 핸들러가 만들고, 쿠키 삭제 헤더는 여기서 미리 실어 둡니다.
      e.cookieUpdate()
          .setCookieHeaders()
          .forEach(cookie -> response.addHeader(HttpHeaders.SET_COOKIE, cookie));
      throw e;
    }
  }

  @Override
  @PostMapping(path = "/web/logout", version = "1")
  public ResponseEntity<Void> webLogout(@Parameter(hidden = true) HttpServletRequest request) {
    return noContent(webAuthSession.logout(request));
  }

  private static void redirect(WebAuthRedirect result, HttpServletResponse response)
      throws IOException {
    result.setCookieHeaders().forEach(cookie -> response.addHeader(HttpHeaders.SET_COOKIE, cookie));
    response.sendRedirect(result.redirectUri());
  }

  private static ResponseEntity<Void> noContent(WebAuthCookieUpdate result) {
    HttpHeaders headers = new HttpHeaders();
    result.setCookieHeaders().forEach(cookie -> headers.add(HttpHeaders.SET_COOKIE, cookie));
    return ResponseEntity.noContent().headers(headers).build();
  }
}
