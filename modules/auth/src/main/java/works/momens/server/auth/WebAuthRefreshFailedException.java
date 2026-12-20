package works.momens.server.auth;

import works.momens.server.common.api.BusinessException;

/**
 * 웹 세션 갱신 실패. 원래 에러 코드는 그대로 두고, 응답에 함께 실을 쿠키 삭제 헤더를 담습니다.
 *
 * <p>실패한 refresh 쿠키가 브라우저에 남으면 열 때마다 재사용 감지가 다시 일어나 그 사용자의 웹 세션을 반복해서 폐기합니다. 표면은 {@link
 * #cookieUpdate()}를 응답 헤더에 붙인 뒤 이 예외를 다시 던져 Standard 에러 body로 응답합니다.
 */
public class WebAuthRefreshFailedException extends BusinessException {

  private final transient WebAuthCookieUpdate cookieUpdate;

  public WebAuthRefreshFailedException(BusinessException cause, WebAuthCookieUpdate cookieUpdate) {
    super(cause.getErrorCode(), cause.getMessage(), cause.getDetails());
    initCause(cause);
    this.cookieUpdate = cookieUpdate;
  }

  public WebAuthCookieUpdate cookieUpdate() {
    return cookieUpdate;
  }
}
