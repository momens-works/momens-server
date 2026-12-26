package works.momens.server.source.connection.oauth;

import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.common.api.BusinessException;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.source.SourceConnectionStatus;
import works.momens.server.source.SourceErrorCode;
import works.momens.server.source.SourceSharingWriter;
import works.momens.server.source.connection.SourceConnection;
import works.momens.server.source.connection.SourceConnectionRepository;
import works.momens.server.source.connection.SourceCredentialRepository;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

@Service
@RequiredArgsConstructor
class SourceSharingConfigurator implements SourceSharingWriter {
  private static final Pattern REPOSITORY =
      Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9-]{0,38}/(?!\\.{1,2}$)[a-zA-Z0-9._-]{1,100}");
  private static final List<String> GITHUB_ROUTING =
      List.of(
          "repository",
          "repositories",
          "repo",
          "full_name",
          "owner",
          "name",
          "repo_owner",
          "repo_name");
  private final TransactionTemplate transactions;
  private final SourceConnectionRepository connections;
  private final SourceCredentialRepository credentials;
  private final TokenEncryptor encryptor;
  private final GitHubRepositoryClient github;
  private final ProjectReader projects;
  private final WorkspaceMembershipReader memberships;

  @Override
  @Transactional(propagation = Propagation.NEVER)
  public void configure(UUID workspaceId, UUID connectionId, UUID userId, Settings settings) {
    String name = settings.repository();
    if ((!settings.shareWithWorkspace() && settings.signalProjectId() != null)
        || (name != null && !REPOSITORY.matcher(name).matches())) {
      throw new BusinessException(SourceErrorCode.SOURCE_INVALID_SHARING);
    }
    String repository = name == null ? null : name.toLowerCase(Locale.ROOT);
    // 외부 요청 중에는 DB 연결과 행 잠금을 점유하지 않습니다. 철회는 토큰 없이도 허용합니다.
    Snapshot before =
        repository == null
            ? null
            : transactions.execute(tx -> snapshot(workspaceId, connectionId, userId, settings));
    if (before != null) {
      github.requireAdmin(decrypt(before.encrypted()), repository);
    }
    transactions.executeWithoutResult(tx -> {
      Snapshot current = snapshot(workspaceId, connectionId, userId, settings);
      if (before != null && !before.matches(current)) {
        throw new BusinessException(SourceErrorCode.SOURCE_CONNECTION_CHANGED);
      }
      UUID projectId = settings.signalProjectId();
      if (projectId != null
          && projects.lockActiveWorkspaceIdOf(projectId).filter(workspaceId::equals).isEmpty()) {
        throw new BusinessException(SourceErrorCode.SOURCE_INVALID_SHARING);
      }
      if (repository != null) {
        // 서로 다른 연결이 같은 저장소를 처음 지정할 때도 한 요청만 성공해야 합니다.
        connections.lockRepository(repository);
        if (connections.hasOtherMapping(connectionId, repository)) {
          throw new BusinessException(SourceErrorCode.SOURCE_REPOSITORY_IN_USE);
        }
      }
      SourceConnection connection = current.connection();
      Map<String, Object> metadata = new LinkedHashMap<>();
      if (connection.getMetadata() != null) {
        metadata.putAll(connection.getMetadata());
      }
      clearSharing(metadata, connection.getSourceType());
      metadata.put("share_with_workspace", settings.shareWithWorkspace());
      if (projectId != null) metadata.put("signal_project_id", projectId.toString());
      if (repository != null) metadata.put("repository", repository);
      if (!metadata.equals(connection.getMetadata())) {
        connections.configureSharing(connectionId, metadata);
        connections.requestResync(connectionId, workspaceId);
      }
    });
  }

  static void clearSharing(Map<String, Object> metadata, String sourceType) {
    metadata.remove("share_with_workspace");
    metadata.remove("signal_project_id");
    if (OAuthProviderRegistry.GITHUB.equals(sourceType)) {
      metadata.keySet().removeAll(GITHUB_ROUTING);
    }
  }

  private Snapshot snapshot(UUID workspaceId, UUID id, UUID userId, Settings settings) {
    var connection =
        connections
            .findForUpdate(id, workspaceId)
            .orElseThrow(() -> new BusinessException(SourceErrorCode.SOURCE_CONNECTION_NOT_FOUND));
    if (memberships
        .roleOf(workspaceId, userId)
        .filter(role -> role.isAtLeast(WorkspaceRole.ADMIN))
        .isEmpty()) {
      throw new BusinessException(SourceErrorCode.SOURCE_CONNECTION_CHANGED);
    }
    if (!settings.shareWithWorkspace() && settings.repository() == null)
      return new Snapshot(connection, null);
    boolean isGitHub = OAuthProviderRegistry.GITHUB.equals(connection.getSourceType());
    if (isGitHub != (settings.repository() != null))
      throw new BusinessException(SourceErrorCode.SOURCE_INVALID_SHARING);
    if (connection.getStatus() != SourceConnectionStatus.ACTIVE
        || !userId.equals(connection.getConnectedByUserId())) {
      throw new BusinessException(SourceErrorCode.SOURCE_REAUTH_REQUIRED);
    }
    var credential =
        credentials
            .findById(id)
            .filter(value ->
                value.getExpiresAt() == null || value.getExpiresAt().isAfter(Instant.now()))
            .orElseThrow(() -> new BusinessException(SourceErrorCode.SOURCE_REAUTH_REQUIRED));
    return new Snapshot(connection, credential.getAccessTokenEnc());
  }

  private String decrypt(byte[] bytes) {
    try {
      String token = encryptor.decrypt(bytes);
      if (!token.isBlank()) return token;
    } catch (IllegalArgumentException | IllegalStateException ex) {
      throw new BusinessException(SourceErrorCode.SOURCE_REAUTH_REQUIRED);
    }
    throw new BusinessException(SourceErrorCode.SOURCE_REAUTH_REQUIRED);
  }

  private record Snapshot(SourceConnection connection, byte[] encrypted) {
    boolean matches(Snapshot other) {
      return Objects.equals(connection.getConnectedAt(), other.connection.getConnectedAt())
          && Objects.equals(connection.getMetadata(), other.connection.getMetadata())
          && Arrays.equals(encrypted, other.encrypted);
    }
  }
}
