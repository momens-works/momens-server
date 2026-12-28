package works.momens.server.web.user;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import org.springframework.http.ResponseEntity;
import works.momens.server.common.api.ApiException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.user.UserErrorCode;
import works.momens.server.web.user.dto.request.DeleteAccountRequest;
import works.momens.server.web.user.dto.response.AccountDeletionCheckResponse;
import works.momens.server.workspace.core.WorkspaceErrorCode;
import works.momens.server.workspace.membership.MembershipErrorCode;

@Tag(name = "User", description = "사용자 프로필 API")
interface AccountDeletionControllerDocs {

  @Operation(
      operationId = "checkAccountDeletion",
      summary = "회원 탈퇴 가능 여부 확인",
      description = "소유권을 먼저 이전해야 하는 워크스페이스와 탈퇴하면 함께 삭제되는 워크스페이스를 조회합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "조회 성공",
      content = @Content(schema = @Schema(implementation = AccountDeletionCheckResponse.class)))
  @ApiException(CommonErrorCode.class)
  AccountDeletionCheckResponse checkDeletion(Principal principal);

  @Operation(
      operationId = "deleteAccount",
      summary = "회원 탈퇴",
      description =
          "현재 로그인한 사용자의 계정을 즉시 삭제합니다. 복구할 수 없습니다. 요청 시점에 워크스페이스를 다시 검사하며, 거부되면 아무것도 삭제하지 않습니다."
              + " 409 응답의 `details.workspace_ids`에 원인이 된 워크스페이스의 식별자를 담습니다."
              + " 응답을 받지 못했으면 다시 요청하고, `AUTH_ACCOUNT_DELETED`(401)를 받으면 탈퇴가 완료된 것입니다."
              + " 탈퇴가 완료된 뒤 access token이 만료됐으면 다른 401을 반환하며, 이때는 세션 갱신 API가 `AUTH_ACCOUNT_DELETED`를 반환합니다."
              + " 탈퇴에 성공한 응답으로 쿠키가 이미 지워졌으면 두 API 모두 `AUTH_ACCOUNT_DELETED`를 반환하지 않습니다.")
  @ApiResponse(responseCode = "204", description = "탈퇴 성공(access/refresh 쿠키 정리)")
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
  ResponseEntity<Void> deleteAccount(
      Principal principal,
      DeleteAccountRequest request,
      @Parameter(hidden = true) HttpServletRequest servletRequest);
}
