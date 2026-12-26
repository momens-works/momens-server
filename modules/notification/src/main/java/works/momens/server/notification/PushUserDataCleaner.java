package works.momens.server.notification;

import java.util.UUID;

/** 탈퇴한 사용자가 push를 받지 않게 합니다. */
public interface PushUserDataCleaner {

  /** 사용자의 모든 설치를 비활성화하고 발송 기록을 지웁니다. 발송 기록에는 사용자 ID가 남기 때문입니다. */
  void cleanUp(UUID userId);
}
