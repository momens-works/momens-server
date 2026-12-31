package works.momens.server.source.connection.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.source.CompleteInstallCommand;
import works.momens.server.source.CompletedInstall;
import works.momens.server.source.SourceErrorCode;
import works.momens.server.source.connection.SourceConnectionRepository;
import works.momens.server.source.connection.SourceCredentialRepository;
import works.momens.server.source.connection.oauth.ProviderDefinition.ClientAuthStyle;
import works.momens.server.source.connection.oauth.ProviderDefinition.IdentityMethod;
import works.momens.server.source.connection.oauth.ProviderDefinition.TokenBodyFormat;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
/**
 * provider 승인 결과를 받아 source 연결과 자격 증명을 저장하는 흐름을 실제 PostgreSQL과 로컬 HTTP 서버로 검증합니다.
 *
 * <p>테스트에서는 provider 정의의 URL을 로컬 HTTP 서버 주소로 교체해 토큰 교환과 사용자 정보 조회를 검증합니다.
 */
class SourceInstallerCompleteIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final String SECRET = "state-secret-that-is-long-enough-for-hs256";
  private static final String TOKEN_KEY =
      Base64.getEncoder()
          .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
  private static final Instant NOW = Instant.parse("2026-08-21T00:00:00Z");

  @Autowired private SourceConnectionRepository connectionRepository;
  @Autowired private SourceCredentialRepository credentialRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private PlatformTransactionManager transactionManager;

  private HttpServer server;
  private final AtomicReference<String> tokenBody = new AtomicReference<>();
  private final AtomicInteger tokenStatus = new AtomicInteger(200);
  private UUID workspaceId;
  private final WorkspaceMembershipReader memberships = mock(WorkspaceMembershipReader.class);

  @BeforeEach
  void setUp() throws IOException {
    tokenBody.set(
        "{\"access_token\":\"tok-1\",\"refresh_token\":\"ref-1\",\"token_type\":\"bearer\"}");
    tokenStatus.set(200);
    server = HttpServer.create(new InetSocketAddress(0), 0);
    server.createContext(
        "/token", exchange -> respond(exchange, tokenStatus.get(), tokenBody.get()));
    server.createContext(
        "/identity",
        exchange -> respond(exchange, 200, "{\"login\":\"jsshin\",\"name\":\"김철수\",\"id\":7}"));
    server.createContext(
        "/slack-identity",
        exchange ->
            respond(
                exchange,
                200,
                "{\"ok\":true,\"team_id\":\"T1\",\"team\":\"모먼스\",\"url\":\"https://new.slack.com/\"}"));
    server.start();
    workspaceId = insertWorkspace();
    when(memberships.roleOf(any(), any())).thenReturn(Optional.of(WorkspaceRole.ADMIN));
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
    jdbcTemplate.update("DELETE FROM source_credentials");
    jdbcTemplate.update("DELETE FROM source_connections");
    jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
    jdbcTemplate.update("DELETE FROM users WHERE email LIKE 'install-test-%'");
  }

  private static void respond(HttpExchange exchange, int status, String body) throws IOException {
    byte[] payload = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, payload.length);
    exchange.getResponseBody().write(payload);
    exchange.close();
  }

  private SourceOAuthProperties properties() {
    return new SourceOAuthProperties(
        "https://api.momens.works/api/source-connections/oauth/callback",
        "https://app.momens.works/settings/sources",
        SECRET,
        TOKEN_KEY,
        Duration.ofMinutes(10),
        Map.of("github", new SourceOAuthProperties.ProviderCredentials("cid", "secret")));
  }

  private SourceInstallerImpl installer() {
    return installer(connectionRepository);
  }

  private SourceInstallerImpl installer(SourceConnectionRepository connections) {
    SourceOAuthProperties properties = properties();
    String base = "http://localhost:" + server.getAddress().getPort();
    ProviderDefinition definition =
        new ProviderDefinition(
            OAuthProviderRegistry.GITHUB,
            base + "/authorize",
            base + "/token",
            List.of("read:user"),
            Map.of(),
            TokenBodyFormat.FORM,
            ClientAuthStyle.REQUEST_BODY,
            base + "/identity",
            IdentityMethod.GET,
            ProviderIdentities::github);
    OAuthProviderRegistry registry =
        new OAuthProviderRegistry(properties) {
          @Override
          Optional<OAuthProvider> find(String sourceType) {
            return OAuthProviderRegistry.GITHUB.equals(OAuthStateSigner.normalize(sourceType))
                ? Optional.of(
                    new OAuthProvider(definition, "cid", "secret", properties.redirectUri()))
                : Optional.empty();
          }
        };
    return new SourceInstallerImpl(
        registry,
        signer(),
        new ProviderOAuthClient(RestClient.builder().build()),
        new TokenEncryptor(TOKEN_KEY),
        connections,
        credentialRepository,
        properties,
        new TransactionTemplate(transactionManager),
        memberships);
  }

  private SourceInstallerImpl figmaInstaller() {
    String base = "http://localhost:" + server.getAddress().getPort();
    return localInstaller(
        new ProviderDefinition(
            OAuthProviderRegistry.FIGMA,
            base + "/authorize",
            base + "/token",
            List.of(),
            Map.of(),
            TokenBodyFormat.FORM,
            ClientAuthStyle.BASIC_HEADER,
            null,
            IdentityMethod.NONE,
            ProviderIdentities::figma));
  }

  private SourceInstallerImpl notionInstaller() {
    String base = "http://localhost:" + server.getAddress().getPort();
    return localInstaller(
        new ProviderDefinition(
            OAuthProviderRegistry.NOTION,
            base + "/authorize",
            base + "/token",
            List.of(),
            Map.of(),
            TokenBodyFormat.JSON,
            ClientAuthStyle.BASIC_HEADER,
            null,
            IdentityMethod.NONE,
            ProviderIdentities::notion));
  }

  private SourceInstallerImpl slackInstaller() {
    String base = "http://localhost:" + server.getAddress().getPort();
    return localInstaller(
        new ProviderDefinition(
            OAuthProviderRegistry.SLACK,
            base + "/authorize",
            base + "/token",
            List.of(),
            Map.of(),
            TokenBodyFormat.FORM,
            ClientAuthStyle.BASIC_HEADER,
            base + "/slack-identity",
            IdentityMethod.POST,
            ProviderIdentities::slack));
  }

  private SourceInstallerImpl localInstaller(ProviderDefinition definition) {
    SourceOAuthProperties properties = properties();
    OAuthProviderRegistry registry =
        new OAuthProviderRegistry(properties) {
          @Override
          Optional<OAuthProvider> find(String sourceType) {
            return definition.sourceType().equals(OAuthStateSigner.normalize(sourceType))
                ? Optional.of(
                    new OAuthProvider(definition, "cid", "secret", properties.redirectUri()))
                : Optional.empty();
          }
        };
    return new SourceInstallerImpl(
        registry,
        signer(),
        new ProviderOAuthClient(RestClient.builder().build()),
        new TokenEncryptor(TOKEN_KEY),
        connectionRepository,
        credentialRepository,
        properties,
        new TransactionTemplate(transactionManager),
        memberships);
  }

  private UUID insertFigmaConnection(
      UUID workspace, String status, String figmaUserId, String accessToken) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO source_connections (id, workspace_id, source_type, status,"
            + " external_workspace_id, created_at, updated_at)"
            + " VALUES (?, ?, 'FIGMA', ?, ?, NOW(), NOW())",
        id,
        workspace,
        status,
        figmaUserId);
    if (accessToken != null) {
      jdbcTemplate.update(
          "INSERT INTO source_credentials (connection_id, access_token_enc) VALUES (?, ?)",
          id,
          new TokenEncryptor(TOKEN_KEY).encrypt(accessToken));
    }
    return id;
  }

  private OAuthStateSigner signer() {
    return new OAuthStateSigner(SECRET, Duration.ofMinutes(10), Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private String state(UUID userId) {
    return signer().sign(new OAuthState(workspaceId, userId, OAuthProviderRegistry.GITHUB));
  }

  @Test
  @DisplayName("승인이 완료되면 연결 정보와 암호화된 토큰을 저장한다")
  void storesConnectionAndEncryptedTokenWhenTheProviderApproves() {
    UUID userId = insertUser();

    CompletedInstall completed =
        installer().completeInstall(new CompleteInstallCommand("code-1", state(userId)));

    assertThat(completed.connection().status()).isEqualTo("ACTIVE");
    assertThat(completed.connection().externalWorkspaceId()).isEqualTo("jsshin");
    assertThat(completed.connection().externalWorkspaceName()).isEqualTo("김철수");
    assertThat(completed.connection().connectedByUserId()).isEqualTo(userId);

    var credential = credentialRepository.findById(completed.connection().id()).orElseThrow();
    assertThat(new TokenEncryptor(TOKEN_KEY).decrypt(credential.getAccessTokenEnc()))
        .isEqualTo("tok-1");
    assertThat(new TokenEncryptor(TOKEN_KEY).decrypt(credential.getRefreshTokenEnc()))
        .isEqualTo("ref-1");
    assertThat(credential.getTokenType()).isEqualTo("bearer");
  }

  @Test
  @DisplayName("같은 외부 계정을 다시 승인하면 기존 연결을 갱신하고 토큰을 교체한다")
  void updatesTheSameConnectionWhenTheSameAccountApprovesAgain() {
    UUID firstUser = insertUser();
    UUID secondUser = insertUser();
    UUID firstId =
        installer()
            .completeInstall(new CompleteInstallCommand("code-1", state(firstUser)))
            .connection()
            .id();

    tokenBody.set("{\"access_token\":\"tok-2\",\"token_type\":\"bearer\"}");
    CompletedInstall second =
        installer().completeInstall(new CompleteInstallCommand("code-2", state(secondUser)));

    assertThat(second.connection().id()).isEqualTo(firstId);
    assertThat(second.connection().connectedByUserId()).isEqualTo(secondUser);
    assertThat(connectionRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId)).hasSize(1);
    assertThat(
            new TokenEncryptor(TOKEN_KEY)
                .decrypt(credentialRepository.findById(firstId).orElseThrow().getAccessTokenEnc()))
        .isEqualTo("tok-2");
  }

  @Test
  @DisplayName("같은 외부 계정의 연결이 두 건이어도 재승인이 실패하지 않는다")
  void updatesEveryDuplicateConnectionWhenTheSameAccountApprovesAgain() {
    UUID firstUser = insertUser();
    installer().completeInstall(new CompleteInstallCommand("code-1", state(firstUser)));
    jdbcTemplate.update(
        "INSERT INTO source_connections (id, workspace_id, source_type, status,"
            + " external_workspace_id, created_at, updated_at)"
            + " VALUES (?, ?, 'GITHUB', 'ACTIVE', 'jsshin', NOW(), NOW())",
        UUID.randomUUID(),
        workspaceId);

    tokenBody.set("{\"access_token\":\"tok-3\",\"token_type\":\"bearer\"}");
    CompletedInstall again =
        installer().completeInstall(new CompleteInstallCommand("code-3", state(insertUser())));

    assertThat(connectionRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId)).hasSize(2);
    assertThat(again.connection().status()).isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("재연결은 수집 설정과 통계를 보존하고 공유 및 저장소 지정을 해제하며 동시 변경을 직렬화한다")
  void reconnectPreservesExistingValuesAndBlocksConcurrentMetadataWritesUntilCommit()
      throws Exception {
    UUID firstUser = insertUser();
    UUID id =
        installer()
            .completeInstall(new CompleteInstallCommand("first", state(firstUser)))
            .connection()
            .id();
    UUID secondUser = insertUser();
    Instant requestedAt = Instant.parse("2026-09-01T00:00:00Z");
    Instant syncedAt = requestedAt.minusSeconds(10);
    Instant workerUpdatedAt = Instant.now().plusSeconds(3600).truncatedTo(ChronoUnit.MICROS);
    jdbcTemplate.update(
        "UPDATE source_connections SET resync_requested_at = ?, last_synced_at = ?,"
            + " captures_read_count = 42, candidates_extracted_count = 7, updated_at = ?,"
            + " metadata = metadata || '{\"repository\":\"momens/api\",\"share_with_workspace\":true,\"signal_project_id\":\"p\",\"branches\":[\"main\"]}'::jsonb WHERE id = ?",
        Timestamp.from(requestedAt),
        Timestamp.from(syncedAt),
        Timestamp.from(workerUpdatedAt),
        id);
    AtomicInteger writerPid = new AtomicInteger();
    AtomicReference<Future<?>> write = new AtomicReference<>();
    CompletedInstall completed;
    try (var executor = Executors.newSingleThreadExecutor()) {
      SourceConnectionRepository interleaved =
          mock(SourceConnectionRepository.class, delegatesTo(connectionRepository));
      doAnswer(
              invocation -> {
                var locked = connectionRepository.findForReconnect(workspaceId, "GITHUB", "jsshin");
                write.set(
                    executor.submit(() ->
                        new TransactionTemplate(transactionManager)
                            .executeWithoutResult(status -> {
                              writerPid.set(
                                  jdbcTemplate.queryForObject(
                                      "SELECT pg_backend_pid()", Integer.class));
                              jdbcTemplate.update(
                                  "UPDATE source_connections SET metadata = metadata"
                                      + " || '{\"repositories\":[\"momens/server\"]}'::jsonb WHERE id = ?",
                                  id);
                            })));
                await()
                    .atMost(Duration.ofSeconds(5))
                    .untilAsserted(() ->
                        assertThat(
                                jdbcTemplate.queryForObject(
                                    "SELECT count(*) FROM pg_locks WHERE pid = ? AND NOT granted",
                                    Long.class,
                                    writerPid.get()))
                            .isPositive());
                return locked;
              })
          .when(interleaved)
          .findForReconnect(workspaceId, "GITHUB", "jsshin");

      completed =
          installer(interleaved)
              .completeInstall(new CompleteInstallCommand("second", state(secondUser)));
      write.get().get(5, TimeUnit.SECONDS);
    }

    var saved = connectionRepository.findById(id).orElseThrow();
    assertThat(saved.getResyncRequestedAt()).isEqualTo(requestedAt);
    assertThat(saved.getLastSyncedAt()).isEqualTo(syncedAt);
    assertThat(saved.getUpdatedAt()).isEqualTo(workerUpdatedAt);
    assertThat(saved.getCapturesReadCount()).isEqualTo(42);
    assertThat(saved.getCandidatesExtractedCount()).isEqualTo(7);
    assertThat(saved.getConnectedByUserId()).isEqualTo(secondUser);
    assertThat(saved.getMetadata())
        .doesNotContainKeys("repository", "share_with_workspace", "signal_project_id")
        .containsEntry("branches", List.of("main"))
        .containsEntry("repositories", List.of("momens/server"))
        .containsEntry("login", "jsshin");
    assertThat(completed.connection().resyncRequestedAt()).isEqualTo(requestedAt);
    assertThat(completed.connection().updatedAt()).isEqualTo(workerUpdatedAt);
    assertThat(completed.connection().capturesReadCount()).isEqualTo(42);
  }

  @Test
  @DisplayName("Slack 재승인은 연결의 수집 필터를 보존하고 팀 URL을 갱신한다")
  void preservesSlackCollectionFiltersOnReconnect() {
    String signedState =
        signer().sign(new OAuthState(workspaceId, insertUser(), OAuthProviderRegistry.SLACK));
    UUID id =
        slackInstaller()
            .completeInstall(new CompleteInstallCommand("first", signedState))
            .connection()
            .id();
    jdbcTemplate.update(
        "UPDATE source_connections SET metadata = metadata || ?::jsonb WHERE id = ?",
        "{\"channel_allowlist\":[\"C1\"],\"channel_blocklist\":[],\"keyword_allowlist\":[\"출시\"],"
            + "\"team_url\":\"https://old.slack.com/\"}",
        id);

    UUID reconnectedId =
        slackInstaller()
            .completeInstall(new CompleteInstallCommand("second", signedState))
            .connection()
            .id();

    assertThat(reconnectedId).isEqualTo(id);
    assertThat(connectionRepository.findById(id).orElseThrow().getMetadata())
        .containsEntry("channel_allowlist", List.of("C1"))
        .containsEntry("channel_blocklist", List.of())
        .containsEntry("keyword_allowlist", List.of("출시"))
        .containsEntry("team_url", "https://new.slack.com/");
  }

  @ParameterizedTest
  @ValueSource(strings = {"[\"page-a\"]", "[]"})
  @DisplayName("Notion 재승인은 빈 목록을 포함한 연결의 페이지 목록을 보존하고 워크스페이스 아이콘을 갱신한다")
  void preservesNotionPageSelectionOnReconnect(String pageIds) {
    tokenBody.set(
        "{\"access_token\":\"tok-1\",\"workspace_id\":\"notion-ws\",\"workspace_icon\":\"old\"}");
    String signedState =
        signer().sign(new OAuthState(workspaceId, insertUser(), OAuthProviderRegistry.NOTION));
    UUID id =
        notionInstaller()
            .completeInstall(new CompleteInstallCommand("first", signedState))
            .connection()
            .id();
    jdbcTemplate.update(
        "UPDATE source_connections SET metadata = metadata || jsonb_build_object('page_ids', ?::jsonb)"
            + " WHERE id = ?",
        pageIds,
        id);

    tokenBody.set(
        "{\"access_token\":\"tok-2\",\"workspace_id\":\"notion-ws\",\"workspace_icon\":\"new\"}");
    UUID reconnectedId =
        notionInstaller()
            .completeInstall(new CompleteInstallCommand("second", signedState))
            .connection()
            .id();

    assertThat(reconnectedId).isEqualTo(id);
    assertThat(connectionRepository.findById(id).orElseThrow().getMetadata())
        .containsEntry("page_ids", pageIds.equals("[]") ? List.of() : List.of("page-a"))
        .containsEntry("workspace_icon", "new");
  }

  @Test
  @DisplayName("Figma 재연결은 같은 Figma 사용자의 모든 연결에 새 token을 저장한다")
  void storesFigmaTokenOnEveryConnectionOfTheSameUser() {
    UUID otherWorkspace = insertWorkspace();
    try {
      UUID elsewhere = insertFigmaConnection(otherWorkspace, "DISABLED", "figma-user", "old");
      UUID duplicate = insertFigmaConnection(workspaceId, "ACTIVE", "figma-user", null);
      UUID otherUser = insertFigmaConnection(workspaceId, "ACTIVE", "other-user", "other");
      tokenBody.set(
          "{\"access_token\":\"tok-1\",\"refresh_token\":\"ref-1\",\"expires_in\":7776000,"
              + "\"user_id_string\":\"figma-user\"}");

      CompletedInstall completed =
          figmaInstaller()
              .completeInstall(
                  new CompleteInstallCommand(
                      "code-1",
                      signer()
                          .sign(
                              new OAuthState(
                                  workspaceId, insertUser(), OAuthProviderRegistry.FIGMA))));

      TokenEncryptor encryptor = new TokenEncryptor(TOKEN_KEY);
      for (UUID id : List.of(completed.connection().id(), elsewhere, duplicate)) {
        var credential = credentialRepository.findById(id).orElseThrow();
        assertThat(encryptor.decrypt(credential.getAccessTokenEnc())).isEqualTo("tok-1");
        assertThat(encryptor.decrypt(credential.getRefreshTokenEnc())).isEqualTo("ref-1");
      }
      assertThat(
              encryptor.decrypt(
                  credentialRepository.findById(otherUser).orElseThrow().getAccessTokenEnc()))
          .isEqualTo("other");
    } finally {
      jdbcTemplate.update("DELETE FROM source_connections WHERE workspace_id = ?", otherWorkspace);
      jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", otherWorkspace);
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"access_token\":\"tok-1\",\"refresh_token\":\"ref-1\",\"user_id_string\":\"figma-user\"}",
        "{\"access_token\":\"tok-1\",\"expires_in\":7776000,\"user_id_string\":\"figma-user\"}",
        "{\"access_token\":\"tok-1\",\"refresh_token\":\" \",\"expires_in\":7776000,"
            + "\"user_id_string\":\"figma-user\"}"
      })
  @DisplayName("Figma가 만료 시각이나 refresh token 없이 token을 반환하면 저장하지 않고 502로 응답한다")
  void rejectsFigmaTokenThatCannotBeRefreshed(String body) {
    UUID existing = insertFigmaConnection(workspaceId, "ACTIVE", "figma-user", "old");
    tokenBody.set(body);

    assertThatThrownBy(() ->
            figmaInstaller()
                .completeInstall(
                    new CompleteInstallCommand(
                        "code-1",
                        signer()
                            .sign(
                                new OAuthState(
                                    workspaceId, insertUser(), OAuthProviderRegistry.FIGMA)))))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", SourceErrorCode.SOURCE_OAUTH_EXCHANGE_FAILED);
    assertThat(
            new TokenEncryptor(TOKEN_KEY)
                .decrypt(credentialRepository.findById(existing).orElseThrow().getAccessTokenEnc()))
        .isEqualTo("old");
  }

  @Test
  @DisplayName("승인 코드나 state가 없으면 거부한다")
  void rejectsRequestWithoutCodeOrState() {
    assertThatThrownBy(
            () -> installer().completeInstall(new CompleteInstallCommand("", state(insertUser()))))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", SourceErrorCode.SOURCE_OAUTH_INVALID_REQUEST);
  }

  @Test
  @DisplayName("검증할 수 없는 state는 거부한다")
  void rejectsStateThatDoesNotVerify() {
    assertThatThrownBy(
            () -> installer().completeInstall(new CompleteInstallCommand("code-1", "not-a-state")))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", SourceErrorCode.SOURCE_OAUTH_INVALID_STATE);
  }

  @Test
  @DisplayName("승인을 시작한 사용자가 지금 관리자 이상의 멤버가 아니면 토큰을 교환하지 않고 연결을 저장하지 않는다")
  void rejectsStateWhoseUserIsNoLongerAdmin() {
    UUID removed = insertUser();
    UUID demoted = insertUser();
    when(memberships.roleOf(workspaceId, removed)).thenReturn(Optional.empty());
    when(memberships.roleOf(workspaceId, demoted)).thenReturn(Optional.of(WorkspaceRole.MEMBER));
    tokenStatus.set(500);

    for (UUID userId : List.of(removed, demoted)) {
      assertThatThrownBy(() ->
              installer().completeInstall(new CompleteInstallCommand("code-1", state(userId))))
          .isInstanceOf(BusinessException.class)
          .hasFieldOrPropertyWithValue("errorCode", SourceErrorCode.SOURCE_OAUTH_INVALID_STATE);
    }
    assertThat(connectionRepository.count()).isZero();
  }

  @Test
  @DisplayName("provider가 토큰 교환을 거부하면 502로 응답한다")
  void reportsBadGatewayWhenTheProviderRejectsTheExchange() {
    tokenStatus.set(500);

    assertThatThrownBy(() ->
            installer()
                .completeInstall(new CompleteInstallCommand("code-1", state(UUID.randomUUID()))))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", SourceErrorCode.SOURCE_OAUTH_EXCHANGE_FAILED);
  }

  @Test
  @DisplayName("provider가 access token을 반환하지 않으면 502로 응답한다")
  void reportsBadGatewayWhenTheProviderReturnsNoAccessToken() {
    tokenBody.set("{\"token_type\":\"bearer\"}");

    assertThatThrownBy(() ->
            installer()
                .completeInstall(new CompleteInstallCommand("code-1", state(UUID.randomUUID()))))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", SourceErrorCode.SOURCE_OAUTH_EXCHANGE_FAILED);
  }

  private UUID insertUser() {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO users (id, email, name, created_at, updated_at)"
            + " VALUES (?, ?, ?, NOW(), NOW())",
        id,
        "install-test-" + id + "@momens.works",
        "김철수");
    return id;
  }

  private UUID insertWorkspace() {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspaces (id, name, slug, created_at, updated_at)"
            + " VALUES (?, ?, ?, NOW(), NOW())",
        id,
        "모먼스",
        "ws-" + id.toString().substring(0, 8));
    return id;
  }
}
