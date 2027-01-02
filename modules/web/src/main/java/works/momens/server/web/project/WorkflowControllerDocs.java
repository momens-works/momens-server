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
import works.momens.server.project.task.TaskErrorCode;
import works.momens.server.web.project.dto.request.CreateProjectStateRequest;
import works.momens.server.web.project.dto.request.EditProjectStateRequest;
import works.momens.server.web.project.dto.request.SaveProjectLabelRequest;
import works.momens.server.web.project.dto.response.WebWorkflowResponse;

@Tag(name = "Web", description = "웹 진입 API")
interface WorkflowControllerDocs {
  @Operation(
      operationId = "getProjectWorkflow",
      summary = "프로젝트 작업 상태와 라벨 조회",
      description = "멤버가 프로젝트에서 사용할 수 있는 작업 상태와 라벨을 조회합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "프로젝트 작업 상태와 라벨 반환",
      content = @Content(schema = @Schema(implementation = WebWorkflowResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebWorkflowResponse getProjectWorkflow(
      @Parameter(description = "프로젝트 식별자") UUID projectId, Principal principal);

  @Operation(
      operationId = "createProjectState",
      summary = "작업 상태 생성",
      description = "관리자가 그룹 마지막에 상태를 추가합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "프로젝트 작업 상태와 라벨 반환",
      content = @Content(schema = @Schema(implementation = WebWorkflowResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebWorkflowResponse createProjectState(
      @Parameter(description = "프로젝트 식별자") UUID projectId,
      CreateProjectStateRequest request,
      Principal principal);

  @Operation(
      operationId = "editProjectState",
      summary = "작업 상태 수정",
      description = "관리자가 이름, 색상, 순서 또는 기본 상태를 변경합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "프로젝트 작업 상태와 라벨 반환",
      content = @Content(schema = @Schema(implementation = WebWorkflowResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebWorkflowResponse editProjectState(
      @Parameter(description = "프로젝트 식별자") UUID projectId,
      @Parameter(description = "상태 식별자") UUID id,
      EditProjectStateRequest request,
      Principal principal);

  @Operation(
      operationId = "deleteProjectState",
      summary = "작업 상태 삭제",
      description = "관리자가 작업을 지정한 대체 상태로 옮기고 기존 상태를 삭제합니다. 각 그룹에는 상태가 하나 이상 필요합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "프로젝트 작업 상태와 라벨 반환",
      content = @Content(schema = @Schema(implementation = WebWorkflowResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  @ApiException(
      value = TaskErrorCode.class,
      codes = {"TASK_NOT_FOUND"})
  WebWorkflowResponse deleteProjectState(
      @Parameter(description = "프로젝트 식별자") UUID projectId,
      @Parameter(description = "상태 식별자") UUID id,
      @Parameter(description = "대체 상태 식별자") UUID replacementId,
      Principal principal);

  @Operation(
      operationId = "createProjectLabel",
      summary = "프로젝트 라벨 생성",
      description = "관리자가 작업에 붙일 라벨을 생성합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "프로젝트 작업 상태와 라벨 반환",
      content = @Content(schema = @Schema(implementation = WebWorkflowResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebWorkflowResponse createProjectLabel(
      @Parameter(description = "프로젝트 식별자") UUID projectId,
      SaveProjectLabelRequest request,
      Principal principal);

  @Operation(
      operationId = "editProjectLabel",
      summary = "프로젝트 라벨 수정",
      description = "관리자가 라벨 이름과 색상을 변경합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "프로젝트 작업 상태와 라벨 반환",
      content = @Content(schema = @Schema(implementation = WebWorkflowResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebWorkflowResponse editProjectLabel(
      @Parameter(description = "프로젝트 식별자") UUID projectId,
      @Parameter(description = "라벨 식별자") UUID id,
      SaveProjectLabelRequest request,
      Principal principal);

  @Operation(
      operationId = "deleteProjectLabel",
      summary = "프로젝트 라벨 삭제",
      description = "관리자가 프로젝트 라벨을 삭제하고 모든 작업에서 해당 라벨을 제거합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "프로젝트 작업 상태와 라벨 반환",
      content = @Content(schema = @Schema(implementation = WebWorkflowResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  @ApiException(
      value = TaskErrorCode.class,
      codes = {"TASK_NOT_FOUND"})
  WebWorkflowResponse deleteProjectLabel(
      @Parameter(description = "프로젝트 식별자") UUID projectId,
      @Parameter(description = "라벨 식별자") UUID id,
      Principal principal);
}
