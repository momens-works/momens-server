package works.momens.server.workspace.core;

import java.util.List;

/**
 * 사용자가 모든 워크스페이스를 떠날 때 owner로서 처리해야 하는 워크스페이스입니다.
 *
 * @param ownershipTransferRequired 다른 멤버가 있어 소유권을 먼저 이전해야 하는 워크스페이스
 * @param toDelete 혼자 쓰고 있어 함께 삭제되는 워크스페이스
 */
public record WorkspaceDeparturePlan(
    List<WorkspaceDetail> ownershipTransferRequired, List<WorkspaceDetail> toDelete) {}
