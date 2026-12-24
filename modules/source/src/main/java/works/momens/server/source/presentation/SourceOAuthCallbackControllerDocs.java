package works.momens.server.source.presentation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import works.momens.server.common.api.ApiException;
import works.momens.server.source.SourceErrorCode;
import works.momens.server.source.presentation.dto.response.SourceOAuthCallbackResponse;

/** provider가 호출하는 공개 경로이므로 로그인 정보 없이 호출되며, 승인 흐름을 시작한 사용자와 워크스페이스, provider는 서명된 state만으로 판정합니다. */
@SecurityRequirements
@Tag(name = "Source", description = "source 연동 API")
interface SourceOAuthCallbackControllerDocs {

  @Operation(
      operationId = "completeSourceConnection",
      summary = "provider 승인 결과 수신",
      description =
          "provider가 승인 결과와 함께 호출하는 경로입니다. state를 검증하고 토큰을 교환한 뒤 연결 정보를 저장합니다."
              + " 돌아갈 URL이 설정되어 있으면 성공과 실패 모두 그 URL로 리다이렉트합니다."
              + " 성공: `workspace_id`, `source_type` 쿼리에 연결한 워크스페이스 id와 source 종류를 전달합니다."
              + " 실패: `?error=`에 다음 값 중 하나를 전달합니다."
              + " `access_denied`: 사용자가 provider에서 승인을 거부함."
              + " `invalid_state`: 승인 코드나 state가 없거나, state가 만료되었거나 올바르지 않거나, 연결을 시작한 사용자가 지금 그 워크스페이스의 admin 이상이 아님."
              + " `provider_error`: provider가 승인 요청을 처리하지 못했거나, 토큰 또는 사용자 정보를 주고받지 못함."
              + " `server_error`: 그 밖의 오류."
              + " 돌아갈 URL이 설정되지 않았으면 성공 시 연결 정보를, 실패 시 오류 응답을 반환합니다.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "302",
        description = "돌아갈 URL이 설정된 경우 성공과 실패 모두 리다이렉트",
        content = @Content),
    @ApiResponse(
        responseCode = "200",
        description = "돌아갈 URL이 설정되지 않은 경우 연결 정보 반환",
        content = @Content(schema = @Schema(implementation = SourceOAuthCallbackResponse.class)))
  })
  @ApiException(
      value = SourceErrorCode.class,
      codes = {
        "SOURCE_OAUTH_ACCESS_DENIED",
        "SOURCE_OAUTH_INVALID_REQUEST",
        "SOURCE_OAUTH_INVALID_STATE",
        "SOURCE_UNSUPPORTED_PROVIDER",
        "SOURCE_PROVIDER_UNCONFIGURED",
        "SOURCE_OAUTH_AUTHORIZE_FAILED",
        "SOURCE_OAUTH_EXCHANGE_FAILED"
      })
  ResponseEntity<SourceOAuthCallbackResponse> callback(
      @Parameter(description = "provider가 발급한 승인 코드") String code,
      @Parameter(description = "연결 시작 시 서버가 서명해 provider에 전달한 값") String state,
      @Parameter(description = "provider가 승인 코드 대신 보내는 오류. 사용자가 거부하면 access_denied입니다.")
          String error);
}
