package works.momens.server.workspace.membership;

import java.util.UUID;

public record LeaveWorkspaceCommand(UUID workspaceId, UUID userId) {}
