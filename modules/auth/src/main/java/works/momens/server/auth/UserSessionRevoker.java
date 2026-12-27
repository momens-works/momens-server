package works.momens.server.auth;

import java.util.UUID;

/** 사용자의 모든 로그인 세션을 끝냅니다. */
public interface UserSessionRevoker {

  /** 웹과 앱의 refresh token을 모두 폐기합니다. 이미 발급한 access token은 폐기하지 않습니다. */
  void revokeAll(UUID userId);
}
