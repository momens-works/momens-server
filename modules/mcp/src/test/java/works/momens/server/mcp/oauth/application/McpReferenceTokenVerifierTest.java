package works.momens.server.mcp.oauth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import works.momens.server.mcp.configuration.McpEndpointProperties;
import works.momens.server.mcp.grant.McpGrantDetail;
import works.momens.server.mcp.grant.McpGrantReader;
import works.momens.server.mcp.grant.McpGrantWriter;
import works.momens.server.mcp.grant.McpScope;
import works.momens.server.mcp.transport.McpAuthenticationContext;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class McpReferenceTokenVerifierTest {
  private static final Instant NOW = Instant.parse("2026-09-27T00:00:00Z");
  private static final String RESOURCE = "https://api.momens.works/api/mcp";
  private static final String RAW = "reference-token";
  private static final String READ = McpScope.TASKS_READ.value();
  private final UUID userId = UUID.randomUUID();
  private final UUID workspaceId = UUID.randomUUID();
  private final UUID grantId = UUID.randomUUID();
  private final RegisteredClient client =
      RegisteredClient.withId("registered-id")
          .clientId("public-client")
          .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
          .redirectUri("http://localhost/callback")
          .scope(READ)
          .build();
  @Mock OAuth2AuthorizationService authorizations;
  @Mock RegisteredClientRepository clients;
  @Mock McpTokenFamilies families;
  @Mock McpGrantReader grants;
  @Mock McpGrantWriter grantWriter;
  @Mock WorkspaceMembershipReader memberships;
  McpReferenceTokenVerifier verifier;
  private CapturedOutput output;
  private int rejectionCount;

  @BeforeEach
  void setup(CapturedOutput output) {
    this.output = output;
    verifier =
        new McpReferenceTokenVerifier(
            authorizations,
            clients,
            families,
            grants,
            grantWriter,
            memberships,
            new McpEndpointProperties(URI.create(RESOURCE), List.of()),
            Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("유효한 token은 token scope와 검증된 workspace만 허용하는 인증 컨텍스트를 반환한다")
  void returnsOnlyTokenScopesAndTheVerifiedWorkspaceContext() {
    stubToken(authorization(NOW.minusSeconds(1), NOW.plusSeconds(60)).build());
    stubGrant(userId, "public-client", List.of(READ, McpScope.TASKS_WRITE.value()));
    when(clients.findById(client.getId())).thenReturn(client);
    when(memberships.joinedAt(workspaceId, userId)).thenReturn(Optional.of(NOW));
    when(grantWriter.recordUsage(grantId, NOW)).thenReturn(true);
    McpAuthenticationContext context = verifier.verify(RAW).orElseThrow();
    assertThat(context.grantId()).isEqualTo(grantId);
    assertThat(context.userId()).isEqualTo(userId);
    assertThat(context.clientId()).isEqualTo(client.getClientId());
    assertThat(context.workspaceId()).isEqualTo(workspaceId);
    assertThat(context.scopes()).containsExactly(READ);
    assertThat(context.permits(workspaceId, McpScope.TASKS_READ)).isTrue();
    assertThat(context.permits(UUID.randomUUID(), McpScope.TASKS_READ)).isFalse();
    assertThat(context.permits(workspaceId, McpScope.TASKS_WRITE)).isFalse();
    assertThat(context.toString()).doesNotContain(RAW);
    verify(grantWriter).recordUsage(grantId, NOW);
  }

  @ParameterizedTest
  @DisplayName("비어 있거나 공백인 token은 조회 없이 empty_token으로 거부한다")
  @NullAndEmptySource
  @ValueSource(strings = " ")
  void rejectsEmptyTokensWithoutLookup(String token) {
    assertRejection(token, "empty_token");
    verifyNoInteractions(authorizations, families, grants, clients, memberships);
  }

  @Test
  @DisplayName("저장되지 않은 token은 access_token_not_found로 거부한다")
  void rejectsUnknownTokens() {
    assertRejection(RAW, "access_token_not_found");
    verifyNoInteractions(families, grants, clients, memberships);
  }

  @Test
  @DisplayName("만료 시각이 현재 시각과 같은 token은 token_expired로 거부한다")
  void rejectsExpiredTokenAtTheExactExpiryBoundary() {
    stubToken(authorization(NOW.minusSeconds(60), NOW).build());
    assertRejection(RAW, "token_expired");
    verifyNoInteractions(families, grants);
  }

  @Test
  @DisplayName("발급 시각이 미래이거나 무효화된 token은 거부한다")
  void rejectsFutureAndInvalidatedTokens() {
    stubToken(authorization(NOW.plusSeconds(1), NOW.plusSeconds(60)).build());
    assertRejection(RAW, "token_not_yet_valid");
    OAuth2Authorization active = authorization(NOW.minusSeconds(1), NOW.plusSeconds(60)).build();
    stubToken(
        OAuth2Authorization.from(active).invalidate(active.getAccessToken().getToken()).build());
    assertRejection(RAW, "token_invalidated");
    verifyNoInteractions(families, grants);
  }

  @Test
  @DisplayName("resource가 다르거나 없는 token은 resource_mismatch_or_missing으로 거부한다")
  void rejectsWrongOrMissingResource() {
    stubToken(
        authorization(NOW.minusSeconds(1), NOW.plusSeconds(60))
            .attribute(
                OAuth2AuthorizationRequest.class.getName(), request("https://other.example/mcp"))
            .build());
    assertRejection(RAW, "resource_mismatch_or_missing");
    stubToken(
        authorization(NOW.minusSeconds(1), NOW.plusSeconds(60))
            .attributes(attributes -> attributes.remove(OAuth2AuthorizationRequest.class.getName()))
            .build());
    assertRejection(RAW, "resource_mismatch_or_missing");
    verifyNoInteractions(families, grants);
  }

  @Test
  @DisplayName("활성 token family나 grant가 없으면 client와 membership 조회 없이 거부한다")
  void rejectsMissingOrRevokedFamilyAndGrant() {
    stubToken(authorization(NOW.minusSeconds(1), NOW.plusSeconds(60)).build());
    assertRejection(RAW, "active_family_not_found");
    when(families.grantId("authorization")).thenReturn(grantId);
    assertRejection(RAW, "active_grant_not_found");
    verifyNoInteractions(clients, memberships);
  }

  @Test
  @DisplayName("grant 사용자가 token 사용자와 다르면 grant_user_mismatch로 거부한다")
  void rejectsDifferentGrantUser() {
    stubToken(authorization(NOW.minusSeconds(1), NOW.plusSeconds(60)).build());
    stubGrant(UUID.randomUUID(), "public-client", List.of(READ));
    assertRejection(RAW, "grant_user_mismatch");
    verifyNoInteractions(clients, memberships);
  }

  @Test
  @DisplayName("client가 없거나 grant의 client와 다르면 거부한다")
  void rejectsDifferentOrMissingClient() {
    stubToken(authorization(NOW.minusSeconds(1), NOW.plusSeconds(60)).build());
    stubGrant(userId, "another-client", List.of(READ));
    assertRejection(RAW, "client_not_found");
    when(clients.findById(client.getId())).thenReturn(client);
    assertRejection(RAW, "grant_client_mismatch");
    verifyNoInteractions(memberships);
  }

  @Test
  @DisplayName("token scope가 grant나 authorization 범위를 벗어나면 거부한다")
  void rejectsScopesOutsideGrantOrAuthorization() {
    stubToken(authorization(NOW.minusSeconds(1), NOW.plusSeconds(60)).build());
    stubGrant(userId, "public-client", List.of(McpScope.TASKS_WRITE.value()));
    when(clients.findById(client.getId())).thenReturn(client);
    assertRejection(RAW, "scopes_outside_grant");
    stubGrant(userId, "public-client", List.of(READ));
    stubToken(
        authorization(NOW.minusSeconds(1), NOW.plusSeconds(60))
            .authorizedScopes(Set.of(McpScope.TASKS_WRITE.value()))
            .build());
    assertRejection(RAW, "scopes_outside_authorization");
    verifyNoInteractions(memberships);
  }

  @Test
  @DisplayName("workspace membership이 없으면 workspace_membership_not_found로 거부한다")
  void rejectsRemovedWorkspaceMembership() {
    stubToken(authorization(NOW.minusSeconds(1), NOW.plusSeconds(60)).build());
    stubGrant(userId, "public-client", List.of(READ));
    when(clients.findById(client.getId())).thenReturn(client);
    assertRejection(RAW, "workspace_membership_not_found");
  }

  @Test
  @DisplayName("grant가 지금 멤버십보다 먼저 만들어졌으면 grant_predates_membership으로 거부한다")
  void rejectsGrantFromEndedMembership() {
    stubToken(authorization(NOW.minusSeconds(1), NOW.plusSeconds(60)).build());
    stubGrant(userId, "public-client", List.of(READ));
    when(clients.findById(client.getId())).thenReturn(client);
    when(memberships.joinedAt(workspaceId, userId)).thenReturn(Optional.of(NOW.plusNanos(1000)));
    assertRejection(RAW, "grant_predates_membership");
  }

  @Test
  @DisplayName("token scope가 비어 있으면 token_scopes_empty로 거부한다")
  void rejectsEmptyScopes() {
    stubToken(
        authorization(NOW.minusSeconds(1), NOW.plusSeconds(60))
            .accessToken(
                new OAuth2AccessToken(
                    OAuth2AccessToken.TokenType.BEARER,
                    RAW,
                    NOW.minusSeconds(1),
                    NOW.plusSeconds(60),
                    Set.of()))
            .build());
    stubGrant(userId, "public-client", List.of(READ));
    when(clients.findById(client.getId())).thenReturn(client);
    assertRejection(RAW, "token_scopes_empty");
    verifyNoInteractions(memberships);
  }

  @Test
  @DisplayName("DB 장애는 인증 거부 로그 없이 예외로 전파한다")
  void propagatesDatabaseFailuresWithoutLoggingAuthenticationRejection() {
    DataAccessResourceFailureException failure =
        new DataAccessResourceFailureException("database unavailable");
    when(authorizations.findByToken(RAW, OAuth2TokenType.ACCESS_TOKEN)).thenThrow(failure);
    assertThatThrownBy(() -> verifier.verify(RAW)).isSameAs(failure);
    verifyNoInteractions(families, grants, clients, memberships);
  }

  @Test
  @DisplayName("검증 중 폐기된 grant에는 사용 시각을 기록하거나 인증을 허용하지 않는다")
  void rejectsGrantRevokedBeforeUsageUpdate() {
    stubToken(authorization(NOW.minusSeconds(1), NOW.plusSeconds(60)).build());
    stubGrant(userId, "public-client", List.of(READ));
    when(clients.findById(client.getId())).thenReturn(client);
    when(memberships.joinedAt(workspaceId, userId)).thenReturn(Optional.of(NOW));
    assertThat(verifier.verify(RAW)).isEmpty();
    verify(grantWriter).recordUsage(grantId, NOW);
    rejectionCount++;
    assertThat(rejectionLogs().getLast()).endsWith("reason=active_grant_not_found");
  }

  @AfterEach
  void logsOnlyExpectedRejectionsWithoutTokenMaterial() {
    assertThat(rejectionLogs()).hasSize(rejectionCount);
    assertThat(output.getAll()).doesNotContain(RAW);
  }

  private void assertRejection(String token, String reason) {
    assertThat(verifier.verify(token)).isEmpty();
    verifyNoInteractions(grantWriter);
    rejectionCount++;
    assertThat(rejectionLogs()).hasSize(rejectionCount);
    assertThat(rejectionLogs().getLast()).endsWith("outcome=rejected reason=" + reason);
  }

  private List<String> rejectionLogs() {
    return output
        .getAll()
        .lines()
        .filter(line -> line.contains("event=mcp_oauth_access_verification"))
        .toList();
  }

  private void stubToken(OAuth2Authorization authorization) {
    when(authorizations.findByToken(RAW, OAuth2TokenType.ACCESS_TOKEN)).thenReturn(authorization);
  }

  private void stubGrant(UUID user, String clientId, List<String> scopes) {
    when(families.grantId("authorization")).thenReturn(grantId);
    when(grants.findActive(grantId))
        .thenReturn(
            Optional.of(
                new McpGrantDetail(grantId, user, clientId, workspaceId, scopes, NOW, null, NOW)));
  }

  private OAuth2Authorization.Builder authorization(Instant issuedAt, Instant expiresAt) {
    return OAuth2Authorization.withRegisteredClient(client)
        .id("authorization")
        .principalName(userId.toString())
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .authorizedScopes(Set.of(READ))
        .attribute(OAuth2AuthorizationRequest.class.getName(), request(RESOURCE))
        .accessToken(
            new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER, RAW, issuedAt, expiresAt, Set.of(READ)));
  }

  private OAuth2AuthorizationRequest request(String resource) {
    return OAuth2AuthorizationRequest.authorizationCode()
        .authorizationUri("https://api.momens.works/api/oauth2/authorize")
        .clientId(client.getClientId())
        .redirectUri("http://localhost/callback")
        .additionalParameters(Map.of("resource", resource))
        .build();
  }
}
