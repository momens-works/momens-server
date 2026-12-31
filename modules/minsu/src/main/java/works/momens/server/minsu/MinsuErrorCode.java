package works.momens.server.minsu;

import lombok.RequiredArgsConstructor;
import works.momens.server.common.api.ErrorCode;

@RequiredArgsConstructor
public enum MinsuErrorCode implements ErrorCode {
  MINSU_SEARCH_UNAVAILABLE(503, "현재 검색을 사용할 수 없습니다."),
  MINSU_SEARCH_TIMEOUT(504, "검색 응답 시간이 초과되었습니다."),
  MINSU_SEARCH_INVALID_RESPONSE(502, "검색 결과를 확인할 수 없습니다.");

  private final int status;
  private final String defaultMessage;

  @Override
  public String code() {
    return name();
  }

  @Override
  public int status() {
    return status;
  }

  @Override
  public String defaultMessage() {
    return defaultMessage;
  }
}
