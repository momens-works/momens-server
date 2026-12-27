package works.momens.server.user;

import java.util.UUID;
import works.momens.server.common.api.CommonErrorCode;

/** 탈퇴한 사용자의 개인정보를 지웁니다. 다른 기록이 사용자를 참조하므로 {@code users} 행은 남깁니다. */
public interface UserDeleter {

  /**
   * 호출자의 트랜잭션이 끝날 때까지 사용자를 잠급니다. 탈퇴 요청이 겹치면 하나만 처리되고, 그동안 이 사용자를 멤버로 추가하지 못합니다.
   *
   * <p>사용자가 없거나 이미 탈퇴했으면 {@link CommonErrorCode#AUTH_ACCOUNT_DELETED} 오류를 발생시킵니다.
   */
  void lock(UUID userId);

  /**
   * 프로필을 비우고 로그인 수단을 지웁니다. 같은 로그인 수단으로 다시 로그인하면 새 사용자가 만들어집니다.
   *
   * <p>다른 모듈의 데이터는 정리하지 않으므로 호출자의 트랜잭션에서만 실행됩니다. 사용자가 없거나 이미 탈퇴했으면 {@link
   * CommonErrorCode#AUTH_ACCOUNT_DELETED} 오류를 발생시킵니다.
   */
  void delete(UUID userId);
}
