package works.momens.server.auth;

import works.momens.server.common.api.BusinessException;

/**
 * 제출된 refresh 쿠키를 거부해 웹 세션 갱신이 실패했습니다. 원래 에러 코드는 그대로 두고, 응답에 함께 실을 쿠키 삭제 헤더를 담습니다.
 *
 * <p>더 이상 사용할 수 없는 refresh token으로 세션 갱신을 반복해서 요청하지 않도록 인증 쿠키를 삭제합니다. 표면이 할 일은 {@link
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
