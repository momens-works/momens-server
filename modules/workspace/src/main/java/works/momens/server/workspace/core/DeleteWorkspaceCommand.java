package works.momens.server.workspace.core;

import java.util.UUID;

public record DeleteWorkspaceCommand(UUID workspaceId, UUID ownerUserId) {}
