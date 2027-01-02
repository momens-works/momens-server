package works.momens.server.web.workspace;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.security.Principal;
import works.momens.server.common.api.ApiException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.user.UserErrorCode;
import works.momens.server.web.workspace.dto.request.AcceptInvitationRequest;
import works.momens.server.web.workspace.dto.request.SendInvitationVerificationCodeRequest;
import works.momens.server.web.workspace.dto.response.AcceptInvitationResponse;
import works.momens.server.web.workspace.dto.response.SendInvitationVerificationCodeResponse;
import works.momens.server.workspace.core.WorkspaceErrorCode;
import works.momens.server.workspace.invitation.InvitationErrorCode;
import works.momens.server.workspace.membership.MembershipErrorCode;

@Tag(name = "Web", description = "웹 진입 API")
interface InvitationAcceptControllerDocs {

  @Operation(
      operationId = "acceptInvitation",
      summary = "워크스페이스 초대 수락",
      description =
          "초대 링크의 토큰으로 워크스페이스 초대를 수락합니다. 로그인한 계정의 이메일과 초대받은 이메일이 일치하지 않는 경우에는 초대받은 이메일로 발송된 인증번호가 필요합니다. 두 이메일이 일치하지 않는 상태에서 인증번호 없이 요청하면 INVITATION_EMAIL_MISMATCH를 반환하며, 오류 응답의 details에 일부를 마스킹한 초대 이메일(masked_email)을 포함합니다. 이미 참여 중인 워크스페이스의 초대인 경우 WORKSPACE_MEMBER_ALREADY_EXISTS를 반환하며, 오류 응답의 details에 해당 워크스페이스의 slug를 포함합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "초대 수락 성공",
      content = @Content(schema = @Schema(implementation = AcceptInvitationResponse.class)))
  @ApiException(
      value = InvitationErrorCode.class,
      codes = {
        "INVITATION_INVALID_TOKEN",
        "INVITATION_NOT_FOUND",
        "INVITATION_ALREADY_ACCEPTED",
        "INVITATION_REVOKED",
        "INVITATION_EXPIRED",
        "INVITATION_EMAIL_MISMATCH",
        "INVITATION_VERIFICATION_CODE_INVALID",
        "INVITATION_VERIFICATION_CODE_EXPIRED",
        "INVITATION_VERIFICATION_ATTEMPTS_EXCEEDED"
      })
  @ApiException(
      value = MembershipErrorCode.class,
      codes = {"WORKSPACE_INVALID_ROLE", "WORKSPACE_MEMBER_ALREADY_EXISTS"})
  @ApiException(
      value = WorkspaceErrorCode.class,
      codes = {"WORKSPACE_NOT_FOUND"})
  @ApiException(
      value = UserErrorCode.class,
      codes = {"USER_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  AcceptInvitationResponse accept(AcceptInvitationRequest request, Principal principal);

  @Operation(
      operationId = "sendInvitationVerificationCode",
      summary = "워크스페이스 초대 인증번호 발송",
      description =
          "로그인한 계정의 이메일과 초대받은 이메일이 일치하지 않는 경우, 초대받은 이메일로 6자리 인증번호를 발송합니다. 인증번호를 재발송하면 이전 인증번호는 무효화되며, 누적된 입력 실패 횟수는 유지됩니다. INVITATION_VERIFICATION_RESEND_TOO_SOON 오류 응답의 details에는 재발송 가능 시각인 resend_available_at을 포함합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "인증번호 발송 성공",
      content =
          @Content(schema = @Schema(implementation = SendInvitationVerificationCodeResponse.class)))
  @ApiException(
      value = InvitationErrorCode.class,
      codes = {
        "INVITATION_INVALID_TOKEN",
        "INVITATION_NOT_FOUND",
        "INVITATION_ALREADY_ACCEPTED",
        "INVITATION_REVOKED",
        "INVITATION_EXPIRED",
        "INVITATION_VERIFICATION_ATTEMPTS_EXCEEDED",
        "INVITATION_VERIFICATION_RESEND_TOO_SOON",
        "INVITATION_VERIFICATION_SEND_LIMIT_EXCEEDED",
        "INVITATION_VERIFICATION_EMAIL_SEND_FAILED"
      })
  @ApiException(
      value = MembershipErrorCode.class,
      codes = {"WORKSPACE_MEMBER_ALREADY_EXISTS"})
  @ApiException(
      value = WorkspaceErrorCode.class,
      codes = {"WORKSPACE_NOT_FOUND"})
  @ApiException(
      value = UserErrorCode.class,
      codes = {"USER_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  SendInvitationVerificationCodeResponse sendVerificationCode(
      SendInvitationVerificationCodeRequest request, Principal principal);
}
