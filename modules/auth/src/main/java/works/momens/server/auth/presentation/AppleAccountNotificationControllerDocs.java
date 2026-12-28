package works.momens.server.auth.presentation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.presentation.dto.request.AppleAccountNotificationRequest;
import works.momens.server.common.api.ApiException;
import works.momens.server.common.api.CommonErrorCode;

@SecurityRequirements
@Tag(name = "Auth", description = "인증 API")
interface AppleAccountNotificationControllerDocs {

  @Operation(
      operationId = "receiveAppleAccountNotification",
      summary = "Apple 계정 변경 알림 수신",
      description =
          "Apple 서버에서 계정 변경 알림을 전달하기 위해 호출하는 API입니다. 사용자가 Apple 계정과 모먼스의 연결을 해제하거나 Apple 계정을 삭제하면, 알림 발생 시각까지 로그인한 모든 세션의 토큰 재발급을 차단하고 해당 시각까지 저장된 Apple refresh token을 삭제합니다. 이미 발급된 access token은 만료될 때까지 사용할 수 있습니다. 이메일 전달 설정 변경 알림, 지원하지 않는 유형의 알림, 연결된 모먼스 계정이 없는 알림은 데이터를 변경하지 않습니다. Apple은 HTTP 200 이외의 응답을 받으면 알림을 다시 전송하므로, 응답 본문이 없더라도 HTTP 204 대신 HTTP 200을 반환합니다.")
  @ApiResponse(responseCode = "200", description = "알림 처리가 완료되었거나 별도의 처리가 필요하지 않음")
  @ApiException(
      value = AuthErrorCode.class,
      codes = {"AUTH_APPLE_TOKEN_INVALID", "AUTH_APPLE_UNCONFIGURED", "AUTH_APPLE_EXCHANGE_FAILED"})
  @ApiException(CommonErrorCode.class)
  void receive(AppleAccountNotificationRequest request);
}
