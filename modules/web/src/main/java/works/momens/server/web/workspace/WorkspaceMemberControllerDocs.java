package works.momens.server.web.workspace;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.security.Principal;
import java.util.UUID;
import works.momens.server.common.api.ApiException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.web.dto.response.WebMessageResponse;
import works.momens.server.web.workspace.dto.request.UpdateWorkspaceMemberRequest;
import works.momens.server.web.workspace.dto.response.WorkspaceMembersResponse;
import works.momens.server.workspace.core.WorkspaceErrorCode;
import works.momens.server.workspace.membership.MembershipErrorCode;

@Tag(name = "Web", description = "웹 진입 API")
interface WorkspaceMemberControllerDocs {

  @Operation(
      operationId = "listWorkspaceMembers",
      summary = "워크스페이스 멤버 목록 조회",
      description = "워크스페이스 멤버를 가입 시각 오름차순으로 조회합니다. 가입 시각이 같으면 사용자 식별자 오름차순으로 정렬합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "목록 조회 성공",
      content = @Content(schema = @Schema(implementation = WorkspaceMembersResponse.class)))
  @ApiException(
      value = WorkspaceErrorCode.class,
      codes = {"WORKSPACE_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WorkspaceMembersResponse list(
      @Parameter(description = "워크스페이스 식별자") UUID workspaceId, Principal principal);

  @Operation(
      operationId = "updateWorkspaceMemberRole",
      summary = "워크스페이스 멤버 권한 수정",
      description = "멤버의 권한을 변경합니다. admin 또는 owner 권한이 필요하며 owner인 멤버는 변경할 수 없습니다.")
  @ApiResponse(
      responseCode = "200",
      description = "수정 성공",
      content = @Content(schema = @Schema(implementation = WebMessageResponse.class)))
  @ApiException(
      value = WorkspaceErrorCode.class,
      codes = {"WORKSPACE_NOT_FOUND"})
  @ApiException(
      value = MembershipErrorCode.class,
      codes = {"WORKSPACE_MEMBER_NOT_FOUND", "WORKSPACE_OWNER_PROTECTED"})
  @ApiException(CommonErrorCode.class)
  WebMessageResponse update(
      @Parameter(description = "워크스페이스 식별자") UUID workspaceId,
      @Parameter(description = "대상 사용자 식별자") UUID userId,
      UpdateWorkspaceMemberRequest request,
      Principal principal);

  @Operation(
      operationId = "transferWorkspaceOwnership",
      summary = "워크스페이스 소유권 이전",
      description = "admin 멤버에게 소유권을 이전합니다. owner 권한이 필요하며 이전한 뒤 요청자의 권한은 admin으로 바뀝니다.")
  @ApiResponse(
      responseCode = "200",
      description = "이전 성공",
      content = @Content(schema = @Schema(implementation = WebMessageResponse.class)))
  @ApiException(
      value = WorkspaceErrorCode.class,
      codes = {"WORKSPACE_NOT_FOUND"})
  @ApiException(
      value = MembershipErrorCode.class,
      codes = {"WORKSPACE_MEMBER_NOT_FOUND", "WORKSPACE_OWNERSHIP_TARGET_NOT_ADMIN"})
  @ApiException(CommonErrorCode.class)
  WebMessageResponse transferOwnership(
      @Parameter(description = "워크스페이스 식별자") UUID workspaceId,
      @Parameter(description = "소유권을 이전받을 사용자 식별자") UUID userId,
      Principal principal);

  @Operation(
      operationId = "removeWorkspaceMember",
      summary = "워크스페이스 멤버 제거",
      description =
          "멤버를 워크스페이스에서 제거합니다. admin 또는 owner 권한이 필요하며 자기 자신과 owner인 멤버는 제거할 수 없습니다."
              + " 제거한 멤버의 이메일로 보낸 대기 중인 초대도 함께 폐기합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "제거 성공",
      content = @Content(schema = @Schema(implementation = WebMessageResponse.class)))
  @ApiException(
      value = WorkspaceErrorCode.class,
      codes = {"WORKSPACE_NOT_FOUND"})
  @ApiException(
      value = MembershipErrorCode.class,
      codes = {
        "WORKSPACE_MEMBER_NOT_FOUND",
        "WORKSPACE_OWNER_PROTECTED",
        "WORKSPACE_SELF_REMOVAL_NOT_ALLOWED"
      })
  @ApiException(CommonErrorCode.class)
  WebMessageResponse remove(
      @Parameter(description = "워크스페이스 식별자") UUID workspaceId,
      @Parameter(description = "대상 사용자 식별자") UUID userId,
      Principal principal);

  @Operation(
      operationId = "leaveWorkspace",
      summary = "워크스페이스 나가기",
      description =
          "요청자가 워크스페이스에서 나갑니다. owner는 소유권을 이전한 뒤에 나갈 수 있습니다."
              + " 요청자의 이메일로 보낸 대기 중인 초대도 함께 폐기합니다."
              + " 이미 나갔거나 멤버가 아니면 AUTH_FORBIDDEN으로 응답하고, 같은 사용자의 나가기 요청이 겹치면 뒤의 요청은 WORKSPACE_MEMBER_NOT_FOUND로 응답합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "나가기 성공",
      content = @Content(schema = @Schema(implementation = WebMessageResponse.class)))
  @ApiException(
      value = WorkspaceErrorCode.class,
      codes = {"WORKSPACE_NOT_FOUND"})
  @ApiException(
      value = MembershipErrorCode.class,
      codes = {"WORKSPACE_MEMBER_NOT_FOUND", "WORKSPACE_OWNER_CANNOT_LEAVE"})
  @ApiException(CommonErrorCode.class)
  WebMessageResponse leave(
      @Parameter(description = "워크스페이스 식별자") UUID workspaceId, Principal principal);
}
