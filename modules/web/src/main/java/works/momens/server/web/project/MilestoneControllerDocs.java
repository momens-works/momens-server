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
import works.momens.server.web.project.dto.request.CreateMilestoneRequest;
import works.momens.server.web.project.dto.request.UpdateMilestoneOwnersRequest;
import works.momens.server.web.project.dto.request.UpdateWebMilestoneRequest;
import works.momens.server.web.project.dto.response.WebMilestoneResponse;

@Tag(name = "Web", description = "웹 진입 API")
interface MilestoneControllerDocs {
  @Operation(
      operationId = "updateWebMilestone",
      summary = "마일스톤 수정",
      description = "멤버가 마일스톤 이름과 목표 날짜를 수정합니다. 생략한 값은 유지합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "마일스톤 수정 성공",
      content = @Content(schema = @Schema(implementation = WebMilestoneResponse.class)))
  @ApiException(CommonErrorCode.class)
  WebMilestoneResponse updateWebMilestone(
      @Parameter(description = "마일스톤 식별자") UUID milestoneId,
      UpdateWebMilestoneRequest request,
      Principal principal);

  @Operation(
      operationId = "deleteWebMilestone",
      summary = "마일스톤 삭제",
      description = "멤버가 마일스톤을 삭제합니다. 작업은 유지하고 마일스톤 연결만 해제합니다.")
  @ApiResponse(responseCode = "204", description = "마일스톤 삭제 성공")
  @ApiException(CommonErrorCode.class)
  @ApiException(
      value = TaskErrorCode.class,
      codes = {"TASK_NOT_FOUND"})
  void deleteWebMilestone(
      @Parameter(description = "마일스톤 식별자") UUID milestoneId,
      @Parameter(description = "조회한 마일스톤 버전") Long version,
      Principal principal);

  @Operation(
      operationId = "createMilestone",
      summary = "마일스톤 생성",
      description = "프로젝트에 마일스톤을 생성하고 소유자 목록과 함께 반환합니다. 소유자를 지정하지 않으면 요청자가 소유자로 지정됩니다.")
  @ApiResponse(
      responseCode = "201",
      description = "마일스톤 생성 성공",
      content = @Content(schema = @Schema(implementation = WebMilestoneResponse.class)))
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebMilestoneResponse createMilestone(
      @Parameter(description = "프로젝트 식별자") UUID projectId,
      CreateMilestoneRequest request,
      Principal principal);

  @Operation(
      operationId = "updateMilestoneOwners",
      summary = "마일스톤 소유자 변경",
      description =
          "마일스톤의 소유자 목록을 교체하고 변경된 마일스톤을 반환합니다. 워크스페이스 멤버면 변경할 수 있습니다. 목록이 그대로면 version과 수정 시각을 바꾸지 않습니다. 마일스톤이나 소속 프로젝트가 없으면 COMMON_NOT_FOUND로 응답합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "변경 성공",
      content = @Content(schema = @Schema(implementation = WebMilestoneResponse.class)))
  @ApiException(CommonErrorCode.class)
  WebMilestoneResponse updateMilestoneOwners(
      @Parameter(description = "마일스톤 식별자") UUID milestoneId,
      UpdateMilestoneOwnersRequest request,
      Principal principal);
}
