package works.momens.server.source.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import works.momens.server.common.api.BusinessException;
import works.momens.server.source.CompletedInstall;
import works.momens.server.source.SourceConnectionDetail;
import works.momens.server.source.SourceErrorCode;
import works.momens.server.source.SourceInstaller;
import works.momens.server.source.presentation.dto.response.SourceOAuthCallbackResponse;

class SourceOAuthCallbackControllerTest {

  private static final String RETURN_URI = "https://app.momens.works/";
  private static final UUID WORKSPACE_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

  private final SourceInstaller installer = mock(SourceInstaller.class);

  @Test
  @DisplayName("승인에 성공하면 워크스페이스 id와 source 종류를 붙여 돌아갈 URL로 보낸다")
  void redirectsWithWorkspaceAndSourceTypeOnSuccess() {
    when(installer.completeInstall(any())).thenReturn(new CompletedInstall(connection()));

    ResponseEntity<SourceOAuthCallbackResponse> response =
        controller(RETURN_URI).callback("code-1", "state-1", null);

    assertThat(response.getStatusCode().value()).isEqualTo(302);
    assertThat(response.getHeaders().getLocation())
        .hasToString(RETURN_URI + "?workspace_id=" + WORKSPACE_ID + "&source_type=SLACK");
  }

  @Test
  @DisplayName("사용자가 승인을 거부하면 토큰을 교환하지 않고 access_denied로 보낸다")
  void redirectsWithAccessDeniedWhenTheUserDenies() {
    ResponseEntity<SourceOAuthCallbackResponse> response =
        controller(RETURN_URI).callback(null, "state-1", "access_denied");

    assertThat(response.getStatusCode().value()).isEqualTo(302);
    assertThat(response.getHeaders().getLocation())
        .hasToString(RETURN_URI + "?error=access_denied");
    verify(installer, never()).completeInstall(any());
  }

  @Test
  @DisplayName("provider가 거부 외의 오류를 보내면 토큰을 교환하지 않고 provider_error로 보낸다")
  void redirectsWithProviderErrorWhenTheProviderSendsAnotherError() {
    ResponseEntity<SourceOAuthCallbackResponse> response =
        controller(RETURN_URI).callback(null, "state-1", "invalid_scope");

    assertThat(response.getStatusCode().value()).isEqualTo(302);
    assertThat(response.getHeaders().getLocation())
        .hasToString(RETURN_URI + "?error=provider_error");
    verify(installer, never()).completeInstall(any());
  }

  @Test
  @DisplayName("승인 코드나 state가 없거나 state가 올바르지 않으면 invalid_state로 보낸다")
  void redirectsWithInvalidStateWhenTheRequestCannotBeVerified() {
    when(installer.completeInstall(any()))
        .thenThrow(new BusinessException(SourceErrorCode.SOURCE_OAUTH_INVALID_REQUEST, Map.of()))
        .thenThrow(new BusinessException(SourceErrorCode.SOURCE_OAUTH_INVALID_STATE, Map.of()));

    assertThat(controller(RETURN_URI).callback(null, "state-1", null).getHeaders().getLocation())
        .hasToString(RETURN_URI + "?error=invalid_state");
    assertThat(controller(RETURN_URI).callback("code-1", "bad", null).getHeaders().getLocation())
        .hasToString(RETURN_URI + "?error=invalid_state");
  }

  @Test
  @DisplayName("provider와 토큰을 주고받지 못하면 provider_error로 보낸다")
  void redirectsWithProviderErrorWhenTheExchangeFails() {
    when(installer.completeInstall(any()))
        .thenThrow(
            new BusinessException(
                SourceErrorCode.SOURCE_OAUTH_EXCHANGE_FAILED, Map.of("provider", "SLACK")));

    assertThat(
            controller(RETURN_URI).callback("code-1", "state-1", null).getHeaders().getLocation())
        .hasToString(RETURN_URI + "?error=provider_error");
  }

  @Test
  @DisplayName("그 밖의 오류와 예기치 못한 예외는 server_error로 보낸다")
  void redirectsWithServerErrorOnOtherFailures() {
    when(installer.completeInstall(any()))
        .thenThrow(
            new BusinessException(
                SourceErrorCode.SOURCE_PROVIDER_UNCONFIGURED, Map.of("provider", "SLACK")))
        .thenThrow(new IllegalStateException("boom"));

    assertThat(
            controller(RETURN_URI).callback("code-1", "state-1", null).getHeaders().getLocation())
        .hasToString(RETURN_URI + "?error=server_error");
    assertThat(
            controller(RETURN_URI).callback("code-1", "state-1", null).getHeaders().getLocation())
        .hasToString(RETURN_URI + "?error=server_error");
  }

  @Test
  @DisplayName("돌아갈 URL에 쿼리가 있으면 기존 쿼리를 유지하고 결과를 덧붙인다")
  void keepsTheExistingQueryOfTheReturnUri() {
    ResponseEntity<SourceOAuthCallbackResponse> response =
        controller(RETURN_URI + "onboarding?step=sources").callback(null, null, "access_denied");

    assertThat(response.getHeaders().getLocation())
        .hasToString(RETURN_URI + "onboarding?step=sources&error=access_denied");
  }

  @Test
  @DisplayName("돌아갈 URL이 없으면 성공 시 연결 정보를 응답하고 실패 시 예외를 그대로 던진다")
  void respondsWithJsonWhenNoReturnUriIsConfigured() {
    when(installer.completeInstall(any())).thenReturn(new CompletedInstall(connection()));

    ResponseEntity<SourceOAuthCallbackResponse> response =
        controller("").callback("code-1", "state-1", null);

    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(response.getBody().workspaceId()).isEqualTo(WORKSPACE_ID);
    assertThatThrownBy(() -> controller(null).callback(null, "state-1", "access_denied"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e ->
                assertThat(e.getErrorCode()).isEqualTo(SourceErrorCode.SOURCE_OAUTH_ACCESS_DENIED));
  }

  private SourceOAuthCallbackController controller(String returnUri) {
    when(installer.callbackReturnUri()).thenReturn(returnUri);
    return new SourceOAuthCallbackController(installer);
  }

  private static SourceConnectionDetail connection() {
    Instant now = Instant.parse("2026-12-23T00:00:00Z");
    return new SourceConnectionDetail(
        UUID.randomUUID(),
        WORKSPACE_ID,
        "SLACK",
        "ACTIVE",
        "T123",
        "모먼스",
        UUID.randomUUID(),
        now,
        null,
        null,
        null,
        0,
        0,
        Map.of(),
        now,
        now);
  }
}
