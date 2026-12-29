package works.momens.server.mobile.pushdevice;

import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import works.momens.server.common.api.CurrentUser;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.mobile.pushdevice.dto.request.RegisterPushDeviceRequest;
import works.momens.server.notification.PushDeviceRegistrar;

/** 설치 lifecycle 정책은 notification에 위임합니다. dev 도구가 아닌 인증 사용자 API입니다. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/me/push-devices")
class PushDeviceController implements PushDeviceControllerDocs {

  private final PushDeviceRegistrationService pushDeviceRegistrationService;
  private final PushDeviceRegistrar pushDeviceRegistrar;

  @Override
  @PutMapping(path = "/{firebaseInstallationId}", version = "1")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void register(
      @PathVariable String firebaseInstallationId,
      @Valid @RequestBody RegisterPushDeviceRequest request,
      Principal principal) {
    UUID userId = CurrentUser.id(principal);
    validateInstallationId(firebaseInstallationId);
    pushDeviceRegistrationService.register(
        userId, firebaseInstallationId, request.fcmRegistrationToken(), request.platform());
  }

  @Override
  @DeleteMapping(path = "/{firebaseInstallationId}", version = "1")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void unregister(@PathVariable String firebaseInstallationId, Principal principal) {
    UUID userId = CurrentUser.id(principal);
    validateInstallationId(firebaseInstallationId);
    pushDeviceRegistrar.unregister(userId, firebaseInstallationId);
  }

  private static void validateInstallationId(String firebaseInstallationId) {
    if (firebaseInstallationId.isBlank()) {
      throw FieldValidationException.forField("firebase_installation_id");
    }
  }
}
