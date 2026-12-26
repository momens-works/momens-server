package works.momens.server.notification.dispatch;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.notification.PushUserDataCleaner;
import works.momens.server.notification.device.PushInstallationDirectory;

@Component
@RequiredArgsConstructor
class PushUserDataCleanerImpl implements PushUserDataCleaner {

  private final PushInstallationDirectory pushInstallationDirectory;
  private final PushDeliveryRepository pushDeliveryRepository;

  @Override
  @Transactional
  public void cleanUp(UUID userId) {
    pushInstallationDirectory.deactivateAllByUserId(userId);
    pushDeliveryRepository.deleteByTargetUserId(userId);
  }
}
