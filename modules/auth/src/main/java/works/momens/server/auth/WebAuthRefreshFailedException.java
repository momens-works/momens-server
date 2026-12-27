package works.momens.server.auth;

import works.momens.server.common.api.BusinessException;

/**
 * 제출된 refresh 쿠키를 거부해 웹 세션 갱신이 실패했습니다. 원래 에러 코드는 그대로 두고, 응답에 함께 실을 쿠키 삭제 헤더를 담습니다.
 *
 * <p>이미 폐기된 refresh token이 쿠키에 남아 있으면 refresh를 요청할 때마다 재사용 감지에 따른 폐기 처리가 반복됩니다. 표면이 할 일은 {@link
 * WebAuthSession#refresh}에 있습니다.
 */
public final class WebAuthRefreshFailedException extends BusinessException {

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
