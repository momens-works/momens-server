package works.momens.server.workspace.invitation;

import java.util.UUID;

public record RevokeInviteeInvitationsCommand(
    UUID workspaceId, UUID inviteeUserId, UUID revokerUserId) {}
