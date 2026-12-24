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
import works.momens.server.context.ContextErrorCode;
import works.momens.server.memory.MemoryErrorCode;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.web.dto.response.WebMessageResponse;
import works.momens.server.web.project.dto.request.CreateMilestoneSourceRefRequest;
import works.momens.server.web.project.dto.response.CreateMilestoneSourceRefResponse;

@Tag(name = "Web", description = "웹 진입 API")
interface ProjectLinkControllerDocs {

  @Operation(
      operationId = "linkProjectMemory",
      summary = "프로젝트에 메모리 연결",
      description =
          "워크스페이스 멤버가 프로젝트에 확정 메모리를 연결하고 프로젝트의 수정 시각을 갱신합니다. 이미 연결되어 있으면 연결은 그대로 두고 같은 응답을 반환합니다.")
  @ApiResponse(
      responseCode = "201",
      description = "연결 성공",
      content = @Content(schema = @Schema(implementation = WebMessageResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(
      value = MemoryErrorCode.class,
      codes = {"MEMORY_NOT_FOUND"})
  @ApiException(
      value = ContextErrorCode.class,
      codes = {"CONTEXT_CROSS_WORKSPACE_LINK_NOT_ALLOWED"})
  @ApiException(CommonErrorCode.class)
  WebMessageResponse linkProjectMemory(
      @Parameter(description = "프로젝트 식별자") UUID projectId,
      @Parameter(description = "메모리 식별자") UUID memoryId,
      Principal principal);

  @Operation(
      operationId = "unlinkProjectMemory",
      summary = "프로젝트의 메모리 연결 해제",
      description = "워크스페이스 멤버가 프로젝트와 메모리의 연결을 해제하고 프로젝트의 수정 시각을 갱신합니다. 해제할 연결이 없으면 404로 응답합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "해제 성공",
      content = @Content(schema = @Schema(implementation = WebMessageResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(
      value = ContextErrorCode.class,
      codes = {"CONTEXT_LINK_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebMessageResponse unlinkProjectMemory(
      @Parameter(description = "프로젝트 식별자") UUID projectId,
      @Parameter(description = "메모리 식별자") UUID memoryId,
      Principal principal);

  @Operation(
      operationId = "linkMilestoneMemory",
      summary = "마일스톤에 근거 메모리 연결",
      description =
          "워크스페이스 멤버가 마일스톤에 확정 메모리를 근거로 연결하고 마일스톤의 수정 시각을 갱신합니다. 이미 연결되어 있으면 연결은 그대로 두고 같은 응답을 반환합니다. 마일스톤이나 소속 프로젝트가 없으면 COMMON_NOT_FOUND로 응답합니다.")
  @ApiResponse(
      responseCode = "201",
      description = "연결 성공",
      content = @Content(schema = @Schema(implementation = WebMessageResponse.class)))
  @ApiException(
      value = MemoryErrorCode.class,
      codes = {"MEMORY_NOT_FOUND"})
  @ApiException(
      value = ContextErrorCode.class,
      codes = {"CONTEXT_CROSS_WORKSPACE_LINK_NOT_ALLOWED"})
  @ApiException(CommonErrorCode.class)
  WebMessageResponse linkMilestoneMemory(
      @Parameter(description = "마일스톤 식별자") UUID milestoneId,
      @Parameter(description = "메모리 식별자") UUID memoryId,
      Principal principal);

  @Operation(
      operationId = "unlinkMilestoneMemory",
      summary = "마일스톤의 근거 메모리 연결 해제",
      description =
          "워크스페이스 멤버가 마일스톤과 메모리의 연결을 해제하고 마일스톤의 수정 시각을 갱신합니다. 해제할 연결이 없으면 404로 응답합니다. 마일스톤이나 소속 프로젝트가 없으면 COMMON_NOT_FOUND로 응답합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "해제 성공",
      content = @Content(schema = @Schema(implementation = WebMessageResponse.class)))
  @ApiException(
      value = ContextErrorCode.class,
      codes = {"CONTEXT_LINK_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebMessageResponse unlinkMilestoneMemory(
      @Parameter(description = "마일스톤 식별자") UUID milestoneId,
      @Parameter(description = "메모리 식별자") UUID memoryId,
      Principal principal);

  @Operation(
      operationId = "linkMilestoneProject",
      summary = "마일스톤에 관련 프로젝트 연결",
      description =
          "워크스페이스 멤버가 마일스톤에 같은 워크스페이스의 프로젝트를 관련 프로젝트로 연결하고 마일스톤의 수정 시각을 갱신합니다. 마일스톤이 속한 프로젝트와는 별개로 저장합니다. 이미 연결되어 있으면 연결은 그대로 두고 같은 응답을 반환합니다. 마일스톤이나 소속 프로젝트가 없으면 COMMON_NOT_FOUND로 응답합니다.")
  @ApiResponse(
      responseCode = "201",
      description = "연결 성공",
      content = @Content(schema = @Schema(implementation = WebMessageResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(
      value = ContextErrorCode.class,
      codes = {"CONTEXT_CROSS_WORKSPACE_LINK_NOT_ALLOWED"})
  @ApiException(CommonErrorCode.class)
  WebMessageResponse linkMilestoneProject(
      @Parameter(description = "마일스톤 식별자") UUID milestoneId,
      @Parameter(description = "연결할 프로젝트 식별자") UUID projectId,
      Principal principal);

  @Operation(
      operationId = "unlinkMilestoneProject",
      summary = "마일스톤의 관련 프로젝트 연결 해제",
      description =
          "워크스페이스 멤버가 마일스톤과 관련 프로젝트의 연결을 해제하고 마일스톤의 수정 시각을 갱신합니다. 해제할 연결이 없으면 404로 응답합니다. 마일스톤이나 소속 프로젝트가 없으면 COMMON_NOT_FOUND로 응답합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "해제 성공",
      content = @Content(schema = @Schema(implementation = WebMessageResponse.class)))
  @ApiException(
      value = ContextErrorCode.class,
      codes = {"CONTEXT_LINK_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebMessageResponse unlinkMilestoneProject(
      @Parameter(description = "마일스톤 식별자") UUID milestoneId,
      @Parameter(description = "연결된 프로젝트 식별자") UUID projectId,
      Principal principal);

  @Operation(
      operationId = "createMilestoneSourceRef",
      summary = "마일스톤에 근거 링크 첨부",
      description =
          "워크스페이스 멤버가 입력한 주소로 source-ref를 생성해 마일스톤에 근거로 연결하고 마일스톤의 수정 시각을 갱신합니다. 같은 주소를 두 번 첨부하면 source-ref가 두 건 생성됩니다. 마일스톤이나 소속 프로젝트가 없으면 COMMON_NOT_FOUND로 응답합니다.")
  @ApiResponse(
      responseCode = "201",
      description = "생성 성공",
      content = @Content(schema = @Schema(implementation = CreateMilestoneSourceRefResponse.class)))
  @ApiException(CommonErrorCode.class)
  CreateMilestoneSourceRefResponse createMilestoneSourceRef(
      @Parameter(description = "마일스톤 식별자") UUID milestoneId,
      CreateMilestoneSourceRefRequest request,
      Principal principal);

  @Operation(
      operationId = "unlinkMilestoneSourceRef",
      summary = "마일스톤의 source-ref 연결 해제",
      description =
          "워크스페이스 멤버가 마일스톤과 source-ref의 연결을 해제하고 마일스톤의 수정 시각을 갱신합니다. source-ref 행은 삭제하지 않습니다. 마일스톤이나 소속 프로젝트가 없으면 COMMON_NOT_FOUND로 응답합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "해제 성공",
      content = @Content(schema = @Schema(implementation = WebMessageResponse.class)))
  @ApiException(
      value = ContextErrorCode.class,
      codes = {"CONTEXT_LINK_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebMessageResponse unlinkMilestoneSourceRef(
      @Parameter(description = "마일스톤 식별자") UUID milestoneId,
      @Parameter(description = "source-ref 식별자") UUID sourceRefId,
      Principal principal);
}
