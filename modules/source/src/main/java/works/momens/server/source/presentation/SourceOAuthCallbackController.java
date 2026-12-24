package works.momens.server.source.presentation;

import java.net.URI;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.ErrorCode;
import works.momens.server.source.CompleteInstallCommand;
import works.momens.server.source.SourceConnectionDetail;
import works.momens.server.source.SourceErrorCode;
import works.momens.server.source.SourceInstaller;
import works.momens.server.source.presentation.dto.response.SourceOAuthCallbackResponse;

/**
 * provider가 승인 결과와 함께 호출하는 OAuth 콜백 endpoint입니다.
 *
 * <p>웹 클라이언트가 호출하는 경로가 아니므로 {@code :web} 모듈이 아닌 이 모듈에서 소유합니다.
 *
 * <p>돌아갈 URL이 설정되어 있으면 성공과 실패 모두 그 URL로 보냅니다. 브라우저에 API 도메인의 JSON 오류를 보이지 않고, 웹이 쿼리로 결과를 구분하게 하기
 * 위해서입니다.
 */
@Slf4j
@RestController
@RequestMapping("/api/source-connections/oauth")
@RequiredArgsConstructor
class SourceOAuthCallbackController implements SourceOAuthCallbackControllerDocs {

  private static final String ACCESS_DENIED = "access_denied";
  private static final int MAX_LOGGED_ERROR_LENGTH = 64;

  private final SourceInstaller sourceInstaller;

  @Override
  @GetMapping(path = "/callback", version = "1")
  public ResponseEntity<SourceOAuthCallbackResponse> callback(
      @RequestParam(name = "code", required = false) String code,
      @RequestParam(name = "state", required = false) String state,
      @RequestParam(name = "error", required = false) String error) {
    String returnUri = sourceInstaller.callbackReturnUri();
    if (returnUri == null || returnUri.isBlank()) {
      return ResponseEntity.ok(SourceOAuthCallbackResponse.from(complete(code, state, error)));
    }
    try {
      SourceConnectionDetail connection = complete(code, state, error);
      return redirect(
          UriComponentsBuilder.fromUriString(returnUri)
              .queryParam("workspace_id", connection.workspaceId())
              .queryParam("source_type", connection.sourceType()));
    } catch (BusinessException e) {
      log.warn(
          "source oauth callback failed: code={} details={}",
          e.getErrorCode().code(),
          e.getDetails());
      return redirect(failure(returnUri, failureError(e.getErrorCode())));
    } catch (RuntimeException e) {
      log.error("source oauth callback failed unexpectedly", e);
      return redirect(failure(returnUri, "server_error"));
    }
  }

  private SourceConnectionDetail complete(String code, String state, String error) {
    // provider는 승인하지 않으면 승인 코드 대신 error를 보냅니다. 사용자 거부는 access_denied이고, invalid_scope나
    // unauthorized_client는 앱 설정 오류, server_error나 temporarily_unavailable은 provider 장애입니다.
    if (error != null && !error.isBlank()) {
      if (ACCESS_DENIED.equals(error)) {
        throw new BusinessException(SourceErrorCode.SOURCE_OAUTH_ACCESS_DENIED, Map.of());
      }
      log.warn("source oauth authorization failed: provider_error={}", loggable(error));
      throw new BusinessException(SourceErrorCode.SOURCE_OAUTH_AUTHORIZE_FAILED, Map.of());
    }
    return sourceInstaller.completeInstall(new CompleteInstallCommand(code, state)).connection();
  }

  /** provider가 보낸 값이므로 로그를 위조하지 못하게 영문, 숫자, 밑줄만 남기고 길이를 제한합니다. */
  private static String loggable(String value) {
    String cleaned = value.replaceAll("[^A-Za-z0-9_]", "");
    return cleaned.length() > MAX_LOGGED_ERROR_LENGTH
        ? cleaned.substring(0, MAX_LOGGED_ERROR_LENGTH)
        : cleaned;
  }

  private static UriComponentsBuilder failure(String returnUri, String error) {
    return UriComponentsBuilder.fromUriString(returnUri).queryParam("error", error);
  }

  private static ResponseEntity<SourceOAuthCallbackResponse> redirect(UriComponentsBuilder uri) {
    return ResponseEntity.status(302)
        .location(URI.create(uri.build().encode().toUriString()))
        .build();
  }

  private static String failureError(ErrorCode errorCode) {
    return switch (errorCode.code()) {
      case "SOURCE_OAUTH_ACCESS_DENIED" -> "access_denied";
      case "SOURCE_OAUTH_INVALID_REQUEST", "SOURCE_OAUTH_INVALID_STATE" -> "invalid_state";
      case "SOURCE_OAUTH_AUTHORIZE_FAILED", "SOURCE_OAUTH_EXCHANGE_FAILED" -> "provider_error";
      default -> "server_error";
    };
  }
}
