package works.momens.server.mcp.grant;

import java.time.Instant;
import java.util.UUID;

/** Port used by grant revocation to invalidate the tokens issued for a grant or a user. */
public interface McpTokenFamilyRevoker {

  void revokeByGrantId(UUID grantId, Instant revokedAt);

  void deleteByUserId(UUID userId);
}
