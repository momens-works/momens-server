package works.momens.server.mobile.pushdevice;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.notification.PushDeviceRegistrar;
import works.momens.server.notification.PushInstallationPlatform;
import works.momens.server.user.UserService;

@Service
@RequiredArgsConstructor
class PushDeviceRegistrationService {

  private final UserService userService;
  private final PushDeviceRegistrar pushDeviceRegistrar;

  /** 인증을 통과한 뒤 탈퇴가 커밋되면 지운 설치가 다시 생기므로, 등록이 커밋될 때까지 탈퇴를 막습니다. */
  @Transactional
  public void register(
      UUID userId,
      String firebaseInstallationId,
      String fcmRegistrationToken,
      PushInstallationPlatform platform) {
    if (!userService.preventDeletionIfActive(userId)) {
      throw new BusinessException(CommonErrorCode.AUTH_ACCOUNT_DELETED);
    }
    pushDeviceRegistrar.register(userId, firebaseInstallationId, fcmRegistrationToken, platform);
  }
}
