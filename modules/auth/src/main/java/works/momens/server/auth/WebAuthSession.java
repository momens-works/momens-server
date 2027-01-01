package works.momens.server.auth;

import jakarta.servlet.http.HttpServletRequest;
import works.momens.server.common.api.CommonErrorCode;

/**
 * 웹 인증 세션 public API(서버 주도 Authorization Code + HttpOnly 쿠키, ADR-0003).
 *
 * <p>토큰이 아니라 <b>전송이 완성된 결과</b>를 돌려줍니다. 쿠키 속성, 리다이렉트 대상, 실패 시 {@code ?error=} 매핑은 모두 auth가 소유하고, 표면
 * 모듈에는 어떤 쿠키 이름도 노출하지 않습니다.
 *
 * <p>요청에서 쿠키를 읽는 일도 auth가 합니다. refresh 쿠키 이름이 설정값이라 표면이 알 수 없고, 핸드셰이크 쿠키 이름도 auth의 지식이기 때문입니다. 세 값
 * 모두 OpenAPI에 노출되지 않는 파라미터라({@code @Parameter(hidden = true)}) 문서 계약에는 영향이 없습니다.
 */
public interface WebAuthSession {

  /**
   * state·PKCE 쿠키를 만들고 Google consent URL을 돌려줍니다. {@code prompt}가 {@code select_account}이면 Google에
   * 계정 선택 화면을 요청하고, 그 밖의 값이나 {@code null}은 무시합니다. 시작에 실패하면 failure-uri로 보냅니다.
   */
  WebAuthRedirect startGoogleLogin(String prompt);

  /**
   * 콜백의 핸드셰이크를 검증하고 code를 교환해 WEB 세션 쿠키를 설정합니다. 핸드셰이크 쿠키는 성공·실패와 무관하게 정리하며, 실패는 failure-uri로 보냅니다.
   */
  WebAuthRedirect completeGoogleLogin(HttpServletRequest request, String code, String state);

  /**
   * Apple 로그인을 시작하는 데 필요한 인증 쿠키와 인증 화면의 URL을 제공합니다. 로그인을 시작할 수 없는 경우에는 예외를 반환하는 대신 로그인 실패 URL을
   * 제공합니다.
   */
  WebAuthRedirect startAppleLogin();

  /**
   * Apple 인증 결과의 유효성이 확인된 경우에만 웹 세션을 발급합니다. 사용자가 인증을 취소한 경우에는 인증용 쿠키의 존재 여부와 관계없이 {@code
   * access_denied}로 처리합니다. 인증용 쿠키는 로그인 결과와 관계없이 삭제합니다.
   */
  WebAuthRedirect completeAppleLogin(
      HttpServletRequest request, String code, String state, String user, String error);

  /**
   * refresh 쿠키를 회전해 새 access/refresh 쿠키를 돌려줍니다. 쿠키가 없거나 무효면 {@link
   * AuthErrorCode#AUTH_REFRESH_TOKEN_INVALID}로, 탈퇴한 사용자의 쿠키면 {@link
   * CommonErrorCode#AUTH_ACCOUNT_DELETED}로 실패합니다. 제출된 쿠키를 거부했다면 {@link
   * WebAuthRefreshFailedException}으로 던지며, 표면은 예외의 쿠키 삭제 헤더를 응답에 붙인 뒤 다시 던져 Standard 에러 body로 응답합니다.
   */
  WebAuthCookieUpdate refresh(HttpServletRequest request);

  /** refresh token을 폐기하고 세션 쿠키를 정리합니다. 쿠키 유무·상태와 무관하게 성공하는 멱등 연산입니다. */
  WebAuthCookieUpdate logout(HttpServletRequest request);
}
