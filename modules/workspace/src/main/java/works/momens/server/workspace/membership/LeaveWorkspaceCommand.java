package works.momens.server.workspace.membership;

import java.util.UUID;

/** 워크스페이스 나가기 요청 값. */
public record LeaveWorkspaceCommand(UUID workspaceId, UUID userId) {}
