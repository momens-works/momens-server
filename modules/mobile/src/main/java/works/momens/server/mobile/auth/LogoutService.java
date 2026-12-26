package works.momens.server.mobile.auth;

import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.auth.MobileAuthService;
import works.momens.server.notification.PushDeviceRegistrar;

@Service
@RequiredArgsConstructor
class LogoutService {

  private final MobileAuthService mobileAuthService;
  private final PushDeviceRegistrar pushDeviceRegistrar;

  /** 세션 폐기와 push 해제를 한 트랜잭션으로 묶어, 하나라도 실패하면 앱이 같은 요청으로 전체를 재시도할 수 있게 합니다. */
  @Transactional
  public void logout(String refreshToken, String firebaseInstallationId) {
    Optional<UUID> userId = mobileAuthService.logout(refreshToken);
    if (firebaseInstallationId != null) {
      userId.ifPresent(id -> pushDeviceRegistrar.unregister(id, firebaseInstallationId));
    }
  }
}
