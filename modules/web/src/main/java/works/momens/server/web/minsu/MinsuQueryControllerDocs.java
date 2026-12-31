package works.momens.server.web.minsu;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.security.Principal;
import java.util.UUID;
import works.momens.server.common.api.ApiException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.minsu.MinsuErrorCode;
import works.momens.server.web.minsu.dto.request.MinsuQueryRequest;
import works.momens.server.web.minsu.dto.response.MinsuQueryResponse;
import works.momens.server.workspace.core.WorkspaceErrorCode;

@Tag(name = "Web", description = "웹 진입 API")
interface MinsuQueryControllerDocs {
  @Operation(
      operationId = "queryMinsu",
      summary = "민수에게 질문하기",
      description = "워크스페이스 멤버가 공유된 자료를 검색합니다. 외부 연결은 활성 상태이고 워크스페이스 공유에 동의한 경우에만 근거로 사용합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "검색 완료",
      content =
          @Content(
              schema = @Schema(implementation = MinsuQueryResponse.class),
              examples =
                  @ExampleObject(
                      name = "empty",
                      value =
                          """
                          {"query":"출시 일정은 언제인가요?","answer":null,"results":[],"evidence":[]}
                          """)))
  @ApiException(
      value = WorkspaceErrorCode.class,
      codes = {"WORKSPACE_NOT_FOUND"})
  @ApiException(MinsuErrorCode.class)
  @ApiException(CommonErrorCode.class)
  MinsuQueryResponse queryMinsu(
      @Parameter(description = "워크스페이스 식별자") UUID workspaceId,
      MinsuQueryRequest request,
      Principal principal);
}
