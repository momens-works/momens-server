package works.momens.server.workspace.core;

import java.util.Set;
import java.util.UUID;

/** 탈퇴하는 사용자를 모든 워크스페이스에서 내보냅니다. */
public interface WorkspaceDeparture {

  WorkspaceDeparturePlan plan(UUID userId);

  /**
   * 혼자 쓰는 워크스페이스는 삭제하고 나머지에서는 나갑니다. 호출자의 트랜잭션에서만 실행됩니다.
   *
   * <p>{@link #plan}을 조회한 뒤에 멤버나 소유권이 바뀔 수 있으므로 다시 판정합니다. 소유권을 이전해야 하는 워크스페이스가 있으면 {@link
   * WorkspaceErrorCode#WORKSPACE_OWNERSHIP_TRANSFER_REQUIRED}, 삭제할 워크스페이스가 {@code
   * confirmedWorkspaceIds}에 없으면 {@link WorkspaceErrorCode#WORKSPACE_DELETION_NOT_CONFIRMED} 오류를
   * 발생시킵니다. {@code confirmedWorkspaceIds}에만 있는 워크스페이스는 삭제하지 않습니다.
   *
   * <p>사용자의 이메일로 보낸 대기 중인 초대도 멤버 여부와 관계없이 모두 폐기하므로 이메일을 지우기 전에 호출해야 합니다.
   */
  void departAll(UUID userId, Set<UUID> confirmedWorkspaceIds);
}
