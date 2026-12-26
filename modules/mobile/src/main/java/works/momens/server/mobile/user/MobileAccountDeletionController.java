package works.momens.server.mobile.user;

import jakarta.validation.Valid;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import works.momens.server.accountdeletion.AccountDeletion;
import works.momens.server.common.api.CurrentUser;
import works.momens.server.mobile.user.dto.request.DeleteAccountRequest;
import works.momens.server.mobile.user.dto.response.AccountDeletionCheckResponse;

@RestController
@RequiredArgsConstructor
class MobileAccountDeletionController implements MobileAccountDeletionControllerDocs {

  private final AccountDeletion accountDeletion;

  @Override
  @GetMapping(path = "/api/mobile/me/deletion-check", version = "1")
  public AccountDeletionCheckResponse checkDeletion(Principal principal) {
    return AccountDeletionCheckResponse.from(accountDeletion.check(CurrentUser.id(principal)));
  }

  @Override
  @PostMapping(path = "/api/mobile/me/deletion", version = "1")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteAccount(Principal principal, @Valid @RequestBody DeleteAccountRequest request) {
    accountDeletion.delete(CurrentUser.id(principal), request.confirmedWorkspaceIds());
  }
}
