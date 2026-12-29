package works.momens.server.source.connection.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.source.connection.SourceConnectionRepository;

@SpringBootTest(
    properties = {
      "momens.source.oauth.redirect-uri=https://api.example/callback",
      "momens.source.oauth.state-secret=long-enough-state-secret-for-test-hs256",
      "momens.source.oauth.token-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
      "momens.source.oauth.providers.github.client-id=test-client",
      "momens.source.oauth.providers.github.client-secret=test-secret"
    })
@AutoConfigureMockMvc
class WebSourceSharingIntegrationTest extends AbstractPostgresIntegrationTest {
  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired AccessTokenTestFactory tokens;
  @Autowired TokenEncryptor encryptor;
  @Autowired TransactionTemplate transactions;
  @Autowired SourceConnectionRepository connections;
  @MockitoBean GitHubRepositoryClient github;
  private final UUID workspace = UUID.randomUUID();
  private final UUID other = UUID.randomUUID();
  private final UUID user = UUID.randomUUID();
  private final UUID id = UUID.randomUUID();
  private final UUID project = UUID.randomUUID();
  private final String repository = "example/" + id;

  @BeforeEach
  void prepare() {
    jdbc.update(
        "INSERT INTO users(id,email,name) VALUES (?,?, 'owner')", user, user + "@example.com");
    jdbc.update(
        "INSERT INTO workspaces(id,name,slug) VALUES (?, 'team', ?),(?, 'other', ?)",
        workspace,
        "team-" + workspace,
        other,
        "other-" + other);
    jdbc.update(
        "INSERT INTO workspace_members(workspace_id,user_id,role) VALUES (?,?,'admin')",
        workspace,
        user);
    jdbc.update(
        "INSERT INTO projects(id,workspace_id,name,owner_id) VALUES (?,?,'project',?)",
        project,
        workspace,
        user);
    jdbc.update(
        """
        INSERT INTO source_connections(id,workspace_id,source_type,status,connected_by_user_id,metadata)
        VALUES (?,?,'GITHUB','ACTIVE',?,'{"login":"original","repo":"old/project"}')
        """,
        id,
        workspace,
        user);
    jdbc.update(
        "INSERT INTO source_credentials(connection_id,access_token_enc) VALUES (?,?)",
        id,
        encryptor.encrypt("secret-token"));
  }

  @AfterEach
  void tearDown() {
    jdbc.update("DELETE FROM source_connections WHERE workspace_id IN (?,?)", workspace, other);
    jdbc.update("DELETE FROM projects WHERE id=?", project);
    jdbc.update("DELETE FROM workspace_members WHERE workspace_id=?", workspace);
    jdbc.update("DELETE FROM workspaces WHERE id IN (?,?)", workspace, other);
    jdbc.update("DELETE FROM users WHERE id=?", user);
  }

  @Test
  @DisplayName("관리자는 저장소 확인 후 공유와 프로젝트를 지정하고 설정이 바뀐 경우에만 재동기화를 요청한다")
  void configuresAndRevokes() throws Exception {
    mvc.perform(request(share())).andExpect(status().isOk());
    verify(github).requireAdmin("secret-token", repository);
    assertThat(metadata())
        .contains("original", repository, project.toString(), "\"share_with_workspace\": true")
        .doesNotContain("old/project", "fake");
    Instant first = resync();
    mvc.perform(request(share())).andExpect(status().isOk());
    assertThat(resync()).isEqualTo(first);
    jdbc.update("DELETE FROM source_credentials WHERE connection_id=?", id);
    jdbc.update("UPDATE source_connections SET connected_by_user_id=NULL WHERE id=?", id);
    mvc.perform(request("{\"share_with_workspace\":false}")).andExpect(status().isOk());
    assertThat(metadata())
        .contains("original", "\"share_with_workspace\": false")
        .doesNotContain("repository", "signal_project_id");
    assertThat(resync()).isAfter(first);
  }

  @Test
  @DisplayName("비공개 수집은 저장소만 검증해 저장하고 워크스페이스 공유를 켜지 않는다")
  void privateCollection() throws Exception {
    mvc.perform(
            request(
                """
                {"repository":"%s","share_with_workspace":false}
                """
                    .formatted(repository)))
        .andExpect(status().isOk());
    verify(github).requireAdmin("secret-token", repository);
    assertThat(metadata()).contains(repository, "\"share_with_workspace\": false");
  }

  @Test
  @DisplayName("일반 멤버는 토큰 확인 전에 거부하고 다른 관리자의 연결로 새 공유를 승인하지 않는다")
  void blocksUnauthorized() throws Exception {
    jdbc.update("UPDATE workspace_members SET role='member' WHERE workspace_id=?", workspace);
    mvc.perform(request(share())).andExpect(status().isForbidden());
    jdbc.update("UPDATE workspace_members SET role='owner' WHERE workspace_id=?", workspace);
    jdbc.update("UPDATE source_connections SET connected_by_user_id=NULL WHERE id=?", id);
    mvc.perform(request(share())).andExpect(status().isConflict());
    verifyNoInteractions(github);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "{\"share_with_workspace\":1}",
        "{\"share_with_workspace\":\"true\"}",
        "{\"share_with_workspace\":true}",
        "{\"share_with_workspace\":true,\"repository\":\"org/..\"}",
        "{\"share_with_workspace\":true,\"repository\":\"https://evil.example/repo\"}"
      })
  @DisplayName("명시적 동의와 유효한 저장소 경로가 없으면 토큰을 사용하지 않는다")
  void rejectsMalformed(String json) throws Exception {
    mvc.perform(request(json)).andExpect(status().isBadRequest());
    verifyNoInteractions(github);
  }

  @Test
  @DisplayName("삭제되거나 보관된 프로젝트와 다른 워크스페이스의 프로젝트는 설정하지 않는다")
  void requiresActiveProject() throws Exception {
    jdbc.update("UPDATE source_connections SET source_type='NOTION' WHERE id=?", id);
    mvc.perform(request(share())).andExpect(status().isBadRequest());
    String json =
        """
        {"share_with_workspace":true,"signal_project_id":"%s"}
        """
            .formatted(project);
    mvc.perform(request(json.replace("true", "false"))).andExpect(status().isBadRequest());
    jdbc.update("UPDATE projects SET status='archived' WHERE id=?", project);
    mvc.perform(request(json)).andExpect(status().isBadRequest());
    jdbc.update("UPDATE projects SET status='active',deleted_at=now() WHERE id=?", project);
    mvc.perform(request(json)).andExpect(status().isBadRequest());
    jdbc.update("UPDATE projects SET workspace_id=?,deleted_at=null WHERE id=?", other, project);
    mvc.perform(request(json)).andExpect(status().isBadRequest());
    jdbc.update("UPDATE projects SET workspace_id=? WHERE id=?", workspace, project);
    mvc.perform(request(json)).andExpect(status().isOk());
    verifyNoInteractions(github);
  }

  @Test
  @DisplayName("다른 워크스페이스에서 이미 쓰는 저장소는 중복 지정할 수 없다")
  void rejectsDuplicate() throws Exception {
    jdbc.update(
        """
        INSERT INTO source_connections(id,workspace_id,source_type,status,metadata)
        VALUES (?,?,'GITHUB','ACTIVE',jsonb_build_object('repository',upper(?)))
        """,
        UUID.randomUUID(),
        other,
        repository);
    mvc.perform(request(share()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("SOURCE_REPOSITORY_IN_USE"));
    assertThat(metadata()).doesNotContain("share_with_workspace");
  }

  @Test
  @DisplayName("두 연결이 같은 저장소를 동시에 지정하면 하나만 성공하고 다른 연결은 충돌을 반환한다")
  void concurrentMappingsHaveOneOwner() throws Exception {
    UUID second = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO source_connections(id,workspace_id,source_type,status,connected_by_user_id)
        VALUES (?,?,'GITHUB','ACTIVE',?)
        """,
        second,
        workspace,
        user);
    jdbc.update(
        "INSERT INTO source_credentials(connection_id,access_token_enc) VALUES (?,?)",
        second,
        encryptor.encrypt("another-token"));

    String body =
        """
        {"repository":"%s","share_with_workspace":true}
        """;
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var requests =
          transactions.execute(tx -> {
            // 두 요청 모두 저장소 지정을 시도한 뒤 한꺼번에 잠금을 풀어 경합시킨다.
            connections.lockRepository(repository);
            var first =
                executor.submit(
                    () -> mvc.perform(request(id, body.formatted(repository))).andReturn());
            var next =
                executor.submit(() ->
                    mvc.perform(request(second, body.formatted("EXAMPLE/" + id))).andReturn());
            await()
                .pollInSameThread()
                .atMost(5, TimeUnit.SECONDS)
                .until(() ->
                    jdbc.queryForObject(
                            """
                            SELECT count(*) FROM pg_locks
                            WHERE NOT granted AND pg_backend_pid() = ANY(pg_blocking_pids(pid))
                            """,
                            Integer.class)
                        == 2);
            return List.of(first, next);
          });
      List<MvcResult> results =
          List.of(
              requests.getFirst().get(10, TimeUnit.SECONDS),
              requests.getLast().get(10, TimeUnit.SECONDS));
      assertThat(results)
          .extracting(result -> result.getResponse().getStatus())
          .containsExactlyInAnyOrder(200, 409);
      for (MvcResult result : results) {
        if (result.getResponse().getStatus() == 409) {
          jsonPath("$.error.code").value("SOURCE_REPOSITORY_IN_USE").match(result);
        }
      }
      assertThat(
              jdbc.queryForList(
                  "SELECT id FROM source_connections WHERE lower(metadata->>'repository')=?",
                  UUID.class,
                  repository))
          .containsExactly(results.getFirst().getResponse().getStatus() == 200 ? id : second);
    }
  }

  @Test
  @DisplayName("저장소 검증 중 자격 증명이 바뀌면 이전 검증 결과를 저장하지 않는다")
  void rejectsStaleVerification() throws Exception {
    doAnswer(
            invocation -> {
              assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
              jdbc.update(
                  "UPDATE source_credentials SET access_token_enc=? WHERE connection_id=?",
                  encryptor.encrypt("other"),
                  id);
              return null;
            })
        .when(github)
        .requireAdmin("secret-token", repository);
    mvc.perform(request(share()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("SOURCE_CONNECTION_CHANGED"));
    assertThat(metadata()).doesNotContain("share_with_workspace");
  }

  @Test
  @DisplayName("만료된 토큰과 비활성 연결로 공유할 수 없다")
  void rejectsExpired() throws Exception {
    jdbc.update(
        "UPDATE source_credentials SET expires_at=now()-interval '1 day' WHERE connection_id=?",
        id);
    mvc.perform(request(share())).andExpect(status().isConflict());
    jdbc.update("UPDATE source_connections SET status='DISABLED' WHERE id=?", id);
    mvc.perform(request(share())).andExpect(status().isConflict());
    verifyNoInteractions(github);
  }

  private String share() {
    return """
    {"share_with_workspace":true,"repository":"%s","signal_project_id":"%s","login":"fake"}
    """
        .formatted(repository, project);
  }

  private String metadata() {
    return jdbc.queryForObject(
        "SELECT metadata::text FROM source_connections WHERE id=?", String.class, id);
  }

  private Instant resync() {
    return jdbc.queryForObject(
            "SELECT resync_requested_at FROM source_connections WHERE id=?", Timestamp.class, id)
        .toInstant();
  }

  private MockHttpServletRequestBuilder request(String body) {
    return request(id, body);
  }

  private MockHttpServletRequestBuilder request(UUID connectionId, String body) {
    return put("/api/source-connections/{id}/sharing", connectionId)
        .header("API-Version", "1")
        .header("Authorization", "Bearer " + tokens.issueAccessToken(user))
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }
}
