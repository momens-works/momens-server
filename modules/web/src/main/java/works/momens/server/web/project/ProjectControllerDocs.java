package works.momens.server.web.project;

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
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.web.project.dto.request.CreateProjectRequest;
import works.momens.server.web.project.dto.request.UpdateProjectOwnersRequest;
import works.momens.server.web.project.dto.response.WebProjectResponse;
import works.momens.server.workspace.core.WorkspaceErrorCode;

@Tag(name = "Web", description = "웹 진입 API")
interface ProjectControllerDocs {

  @Operation(
      operationId = "createProject",
      summary = "프로젝트 생성",
      description = "워크스페이스에 프로젝트를 생성하고, 발급된 라벨과 소유자 목록을 포함해 반환합니다. 입력값이 허용 범위를 벗어나면 400을 반환합니다.")
  @ApiResponse(
      responseCode = "201",
      description = "프로젝트 생성 성공",
      content = @Content(schema = @Schema(implementation = WebProjectResponse.class)))
  @ApiException(
      value = WorkspaceErrorCode.class,
      codes = {"WORKSPACE_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebProjectResponse createProject(
      @Parameter(description = "워크스페이스 식별자") UUID workspaceId,
      CreateProjectRequest request,
      Principal principal);

  @Operation(
      operationId = "updateProjectOwners",
      summary = "프로젝트 소유자 변경",
      description =
          "프로젝트의 소유자 목록을 교체하고 변경된 프로젝트를 반환합니다. 워크스페이스 admin 이상의 권한이 필요합니다. 소유자 구성과 목록의 첫 번째 사용자가 모두 같으면 수정 시각을 바꾸지 않습니다.")
  @ApiResponse(
      responseCode = "200",
      description = "변경 성공",
      content = @Content(schema = @Schema(implementation = WebProjectResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebProjectResponse updateProjectOwners(
      @Parameter(description = "프로젝트 식별자") UUID projectId,
      UpdateProjectOwnersRequest request,
      Principal principal);
}
