package works.momens.server.mcp.grant;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface McpGrantReader {

  Optional<McpGrantDetail> findActive(UUID grantId);

  /**
   * Active connections this user approved in this workspace since the current membership began,
   * newest first.
   */
  List<McpGrantConnection> findActiveConnections(UUID workspaceId, UUID userId);
}
