package works.momens.server.mobile.user;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.security.Principal;
import works.momens.server.common.api.ApiException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.mobile.user.dto.request.DeleteAccountRequest;
import works.momens.server.mobile.user.dto.response.AccountDeletionCheckResponse;
import works.momens.server.user.UserErrorCode;
import works.momens.server.workspace.core.WorkspaceErrorCode;
import works.momens.server.workspace.membership.MembershipErrorCode;

@Tag(name = "Mobile", description = "모바일 앱 진입 API")
interface MobileAccountDeletionControllerDocs {

  @Operation(
      operationId = "mobileCheckAccountDeletion",
      summary = "회원 탈퇴 가능 여부 확인",
      description = "소유권을 먼저 이전해야 하는 워크스페이스와 탈퇴하면 함께 삭제되는 워크스페이스를 조회합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "조회 성공",
      content = @Content(schema = @Schema(implementation = AccountDeletionCheckResponse.class)))
  @ApiException(CommonErrorCode.class)
  AccountDeletionCheckResponse checkDeletion(Principal principal);

  @Operation(
      operationId = "mobileDeleteAccount",
      summary = "회원 탈퇴",
      description =
          "현재 로그인한 사용자의 계정을 즉시 삭제합니다. 복구할 수 없습니다. 요청 시점에 워크스페이스를 다시 검사하며, 거부되면 아무것도 삭제하지 않습니다."
              + " 409 응답의 `details.workspace_ids`에 원인이 된 워크스페이스의 식별자를 담습니다.")
  @ApiResponse(responseCode = "204", description = "탈퇴 성공")
  @ApiException(
      value = UserErrorCode.class,
      codes = {"USER_NOT_FOUND"})
  @ApiException(
      value = WorkspaceErrorCode.class,
      codes = {"WORKSPACE_OWNERSHIP_TRANSFER_REQUIRED", "WORKSPACE_DELETION_NOT_CONFIRMED"})
  @ApiException(
      value = MembershipErrorCode.class,
      codes = {"WORKSPACE_MEMBER_NOT_FOUND", "WORKSPACE_OWNER_CANNOT_LEAVE"})
  @ApiException(CommonErrorCode.class)
  void deleteAccount(Principal principal, DeleteAccountRequest request);
}
