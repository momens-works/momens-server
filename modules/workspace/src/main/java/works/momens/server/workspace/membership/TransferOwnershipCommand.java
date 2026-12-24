package works.momens.server.workspace.membership;

import java.util.UUID;

/** 소유권 이전 요청 값. {@code ownerUserId}는 소유권을 넘기는 현재 owner입니다. */
public record TransferOwnershipCommand(UUID workspaceId, UUID ownerUserId, UUID targetUserId) {}
