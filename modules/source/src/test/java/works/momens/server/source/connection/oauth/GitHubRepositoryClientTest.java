package works.momens.server.source.connection.oauth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import works.momens.server.common.api.BusinessException;
import works.momens.server.source.SourceErrorCode;

class GitHubRepositoryClientTest {
  private final RestClient.Builder builder = RestClient.builder().baseUrl("https://api.github.com");
  private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
  private final GitHubRepositoryClient client = new GitHubRepositoryClient(builder.build());

  @Test
  @DisplayName("지정한 저장소의 관리자 권한이 확인되면 대소문자 차이를 허용한다")
  void verifiesAdmin() {
    server
        .expect(requestTo("https://api.github.com/repos/team/repo"))
        .andExpect(header("Authorization", "Bearer test-token"))
        .andRespond(
            withSuccess(
                """
                {"full_name":"Team/Repo","permissions":{"admin":true}}
                """,
                MediaType.APPLICATION_JSON));
    client.requireAdmin("test-token", "team/repo");
    server.verify();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"full_name\":\"team/repo\",\"permissions\":{\"admin\":false}}",
        "{\"full_name\":\"team/repo\",\"permissions\":{\"admin\":\"true\"}}",
        "{\"full_name\":\"team/repo\"}",
        "{\"full_name\":\"team/other\",\"permissions\":{\"admin\":true}}"
      })
  @DisplayName("관리 권한을 확인할 수 없거나 저장소가 다르면 거부한다")
  void rejectsPublicOrRenamedRepository(String response) {
    server
        .expect(requestTo("https://api.github.com/repos/team/repo"))
        .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
    assertError(SourceErrorCode.SOURCE_GITHUB_ADMIN_REQUIRED);
  }

  @Test
  @DisplayName("다른 호스트로 이동하는 응답은 승인으로 처리하지 않는다")
  void rejectsRedirect() {
    server
        .expect(requestTo("https://api.github.com/repos/team/repo"))
        .andRespond(withStatus(HttpStatus.FOUND).header("Location", "https://invalid.example/"));
    assertError(SourceErrorCode.SOURCE_GITHUB_ADMIN_REQUIRED);
  }

  @Test
  @DisplayName("토큰 거부는 provider 응답을 노출하지 않고 재승인을 안내한다")
  void reauth() {
    server
        .expect(requestTo("https://api.github.com/repos/team/repo"))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("test-token"));
    assertError(SourceErrorCode.SOURCE_REAUTH_REQUIRED);
  }

  private void assertError(SourceErrorCode error) {
    assertThatThrownBy(() -> client.requireAdmin("test-token", "team/repo"))
        .isInstanceOf(BusinessException.class)
        .hasMessage(error.defaultMessage())
        .hasNoCause();
    server.verify();
  }
}
