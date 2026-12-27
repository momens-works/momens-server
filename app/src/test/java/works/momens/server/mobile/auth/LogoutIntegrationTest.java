package works.momens.server.mobile.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.notification.PushDeviceRegistrar;
import works.momens.server.notification.PushInstallationPlatform;
import works.momens.server.user.UserService;

@SpringBootTest
@AutoConfigureMockMvc
class LogoutIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenTestFactory tokens;
  @Autowired private UserService userService;
  @MockitoSpyBean private PushDeviceRegistrar pushDeviceRegistrar;

  private UUID userId;
  private String installationId;
  private String refreshToken;

  @BeforeEach
  void setUp() {
    userId =
        userService.findOrCreate("logout-" + UUID.randomUUID() + "@momens.works", "홍길동", null).id();
    installationId = "fid-" + UUID.randomUUID();
    refreshToken = tokens.issueMobileRefreshToken(userId);
    register(userId);
  }

  @Test
  @DisplayName("로그아웃하면 세션과 push 연결이 함께 끝나고 같은 요청을 다시 보내도 성공한다")
  void endsSessionAndPushTogether() throws Exception {
    logout(refreshToken, installationId).andExpect(status().isOk());

    assertThat(sessionActive()).isFalse();
    assertThat(pushActive()).isFalse();

    logout(refreshToken, installationId).andExpect(status().isOk());
  }

  @Test
  @DisplayName("설치 ID를 보내지 않으면 세션만 끝난다")
  void withoutInstallationIdKeepsPush() throws Exception {
    logout("{\"refresh_token\":\"%s\"}".formatted(refreshToken)).andExpect(status().isOk());

    assertThat(sessionActive()).isFalse();
    assertThat(pushActive()).isTrue();
  }

  @Test
  @DisplayName("만료된 refresh token으로도 push 연결을 해제한다")
  void expiredTokenUnregistersPush() throws Exception {
    jdbc.update(
        "UPDATE refresh_tokens SET expires_at = NOW() - INTERVAL '1 day' WHERE user_id = ?",
        userId);

    logout(refreshToken, installationId).andExpect(status().isOk());

    assertThat(pushActive()).isFalse();
  }

  @Test
  @DisplayName("이미 폐기된 refresh token으로도 push 연결을 해제한다")
  void revokedTokenUnregistersPush() throws Exception {
    jdbc.update("UPDATE refresh_tokens SET revoked_at = NOW() WHERE user_id = ?", userId);

    logout(refreshToken, installationId).andExpect(status().isOk());

    assertThat(pushActive()).isFalse();
  }

  @Test
  @DisplayName("서버에 기록이 없는 refresh token이면 push 연결을 바꾸지 않고 성공한다")
  void unknownTokenKeepsPush() throws Exception {
    logout("unknown-refresh-token", installationId).andExpect(status().isOk());

    assertThat(pushActive()).isTrue();
  }

  @Test
  @DisplayName("다른 사용자가 소유한 설치의 push 연결은 바꾸지 않는다")
  void keepsPushOwnedByAnotherUser() throws Exception {
    register(UUID.randomUUID());

    logout(refreshToken, installationId).andExpect(status().isOk());

    assertThat(sessionActive()).isFalse();
    assertThat(pushActive()).isTrue();
  }

  @Test
  @DisplayName("push 해제에 실패하면 세션 폐기도 되돌린다")
  void rollsBackSessionWhenUnregisterFails() throws Exception {
    doThrow(new DataAccessResourceFailureException("push store unavailable"))
        .when(pushDeviceRegistrar)
        .unregister(any(), any());

    logout(refreshToken, installationId).andExpect(status().isInternalServerError());

    assertThat(sessionActive()).isTrue();
  }

  @Test
  @DisplayName("공백 설치 ID는 검증 오류로 거부하고 세션을 유지한다")
  void rejectsBlankInstallationId() throws Exception {
    logout(refreshToken, " ")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("firebase_installation_id"));

    assertThat(sessionActive()).isTrue();
  }

  private void register(UUID owner) {
    pushDeviceRegistrar.register(
        owner, installationId, "fcm-" + installationId, PushInstallationPlatform.ANDROID);
  }

  private ResultActions logout(String token, String fid) throws Exception {
    return logout(
        "{\"refresh_token\":\"%s\",\"firebase_installation_id\":\"%s\"}".formatted(token, fid));
  }

  private ResultActions logout(String body) throws Exception {
    return mockMvc.perform(
        post("/api/auth/logout")
            .header("API-Version", "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private boolean sessionActive() {
    return jdbc.queryForObject(
        "SELECT revoked_at IS NULL FROM refresh_tokens WHERE user_id = ?", Boolean.class, userId);
  }

  private boolean pushActive() {
    return jdbc.queryForObject(
        "SELECT active FROM push_installations WHERE firebase_installation_id = ?",
        Boolean.class,
        installationId);
  }
}
