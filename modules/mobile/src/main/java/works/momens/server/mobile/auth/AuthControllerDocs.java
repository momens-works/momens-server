package works.momens.server.mobile.auth;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.common.api.ApiException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.mobile.auth.dto.request.AppleTokenRequest;
import works.momens.server.mobile.auth.dto.request.GoogleTokenRequest;
import works.momens.server.mobile.auth.dto.request.LogoutRequest;
import works.momens.server.mobile.auth.dto.request.RefreshTokenRequest;
import works.momens.server.mobile.auth.dto.response.AuthMessageResponse;
import works.momens.server.mobile.auth.dto.response.TokenResponse;
import works.momens.server.user.UserErrorCode;

/**
 * 인증 API 문서. 이 엔드포인트들은 모두 공개이므로(요청 본문의 자격 증명으로 동작하고 SecurityConfig의 공개 체인에 속한다) OpenApiConfig가 적용한
 * 전역 Bearer 요구에서 {@code @SecurityRequirements}(빈 값)로 제외한다. 이렇게 해야 문서에도 인증 없이 호출하는 엔드포인트로
 * 표시된다(MOM-83).
 */
@Tag(name = "Auth", description = "인증 API")
interface AuthControllerDocs {

  @Operation(
      operationId = "loginWithGoogleToken",
      summary = "모바일 Google ID 토큰 교환",
      description = "Google ID 토큰을 검증하고 Momens access/refresh token을 발급합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "토큰 발급 성공",
      content = @Content(schema = @Schema(implementation = TokenResponse.class)))
  @SecurityRequirements
  @ApiException(
      value = AuthErrorCode.class,
      codes = {"AUTH_GOOGLE_TOKEN_INVALID", "AUTH_GOOGLE_EMAIL_NOT_VERIFIED"})
  @ApiException(
      value = UserErrorCode.class,
      codes = {"USER_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  TokenResponse loginWithGoogleToken(GoogleTokenRequest request);

  @Operation(
      operationId = "loginWithAppleToken",
      summary = "모바일 Apple 로그인",
      description =
          "Apple 인증 정보를 검증하고 Momens access token과 refresh token을 발급합니다. Apple 계정에 연결된 모먼스 계정이 없으면 신규 계정을 생성합니다. 동일한 이메일을 사용하는 Google 계정이 있더라도 별도의 계정으로 관리합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "토큰 발급 성공",
      content = @Content(schema = @Schema(implementation = TokenResponse.class)))
  @SecurityRequirements
  @ApiException(
      value = AuthErrorCode.class,
      codes = {
        "AUTH_APPLE_TOKEN_INVALID",
        "AUTH_APPLE_EMAIL_NOT_VERIFIED",
        "AUTH_APPLE_EXCHANGE_FAILED",
        "AUTH_APPLE_UNCONFIGURED"
      })
  @ApiException(
      value = UserErrorCode.class,
      codes = {"USER_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  TokenResponse loginWithAppleToken(AppleTokenRequest request);

  @Operation(
      operationId = "refreshAccessToken",
      summary = "Access token 재발급",
      description = "Refresh token을 회전하고 새 access/refresh token을 발급합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "토큰 재발급 성공",
      content = @Content(schema = @Schema(implementation = TokenResponse.class)))
  @SecurityRequirements
  @ApiException(
      value = AuthErrorCode.class,
      codes = {"AUTH_REFRESH_TOKEN_INVALID"})
  @ApiException(CommonErrorCode.class)
  TokenResponse refresh(RefreshTokenRequest request);

  @Operation(
      operationId = "logout",
      summary = "로그아웃",
      description =
          "Refresh token을 폐기하고, Firebase Installation ID를 보내면 그 token의 사용자가 소유한 설치의 push 연결도 함께 해제합니다."
              + " 처리 중 하나라도 실패하면 둘 다 반영하지 않습니다. 이미 폐기되었거나 만료된 refresh token으로도 push 연결을 해제하므로 같은 요청을"
              + " 다시 보낼 수 있습니다. 서버에 기록이 없는 refresh token이면 push 연결을 바꾸지 않고 200으로 응답합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "로그아웃 성공",
      content = @Content(schema = @Schema(implementation = AuthMessageResponse.class)))
  @SecurityRequirements
  @ApiException(CommonErrorCode.class)
  AuthMessageResponse logout(LogoutRequest request);
}
