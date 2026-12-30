package works.momens.server.auth;

import java.util.UUID;

/** 탈퇴한 사용자의 Apple 토큰을 폐기해 Apple 계정과 모먼스의 연결을 끊습니다. */
public interface AppleTokenRevocation {

  /**
   * 저장된 Apple 토큰을 폐기 대상으로 표시합니다. Apple 호출은 커밋된 뒤 주기 작업이 처리하므로 Apple 장애가 호출자를 막지 않습니다. 저장된 토큰이 없으면
   * 아무것도 하지 않습니다.
   */
  void request(UUID userId);
}
