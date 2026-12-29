package works.momens.server.web.user;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import works.momens.server.accountdeletion.AccountDeletion;
import works.momens.server.auth.WebAuthSession;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CurrentUser;
import works.momens.server.user.UserErrorCode;
import works.momens.server.web.user.dto.request.DeleteAccountRequest;
import works.momens.server.web.user.dto.response.AccountDeletionCheckResponse;

@RestController
@RequiredArgsConstructor
class AccountDeletionController implements AccountDeletionControllerDocs {

  private final AccountDeletion accountDeletion;
  private final WebAuthSession webAuthSession;

  @Override
  @GetMapping(path = "/api/me/deletion-check", version = "1")
  public AccountDeletionCheckResponse checkDeletion(Principal principal) {
    return AccountDeletionCheckResponse.from(accountDeletion.check(CurrentUser.id(principal)));
  }

  @Override
  @PostMapping(path = "/api/me/deletion", version = "1")
  public ResponseEntity<Void> deleteAccount(
      Principal principal,
      @Valid @RequestBody DeleteAccountRequest request,
      HttpServletRequest servletRequest) {
    UUID userId = CurrentUser.id(principal);
    // 확인 화면을 연 뒤 다른 탭에서 계정을 바꾸면 쿠키도 바뀌므로, 사용자가 확인한 계정인지 비교합니다.
    if (!userId.equals(request.userId())) {
      throw new BusinessException(UserErrorCode.USER_DELETION_TARGET_MISMATCH);
    }
    accountDeletion.delete(userId, request.confirmedWorkspaceIds());
    HttpHeaders headers = new HttpHeaders();
    webAuthSession
        .logout(servletRequest)
        .setCookieHeaders()
        .forEach(cookie -> headers.add(HttpHeaders.SET_COOKIE, cookie));
    return ResponseEntity.noContent().headers(headers).build();
  }
}
