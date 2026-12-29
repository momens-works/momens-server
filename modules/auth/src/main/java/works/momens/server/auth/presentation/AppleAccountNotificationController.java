package works.momens.server.auth.presentation;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import works.momens.server.auth.internal.application.AppleAccountNotificationService;
import works.momens.server.auth.presentation.dto.request.AppleAccountNotificationRequest;

@RestController
@RequestMapping("/api/auth/apple")
@RequiredArgsConstructor
class AppleAccountNotificationController implements AppleAccountNotificationControllerDocs {

  private final AppleAccountNotificationService appleAccountNotificationService;

  @Override
  @PostMapping(path = "/notifications", version = "1")
  public void receive(@Valid @RequestBody AppleAccountNotificationRequest request) {
    appleAccountNotificationService.process(request.payload());
  }
}
