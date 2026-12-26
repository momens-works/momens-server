package works.momens.server.accountdeletion;

import java.util.Set;
import java.util.UUID;
import works.momens.server.workspace.core.WorkspaceDeparturePlan;

/** 회원 탈퇴 가능 여부를 확인하고 탈퇴를 처리합니다. 본인 확인은 호출자가 맡습니다. */
public interface AccountDeletion {

  WorkspaceDeparturePlan check(UUID userId);

  /**
   * 하나라도 실패하면 모두 되돌리고 계정을 유지합니다.
   *
   * @param confirmedWorkspaceIds 사용자가 함께 삭제하는 데 동의한 워크스페이스
   */
  void delete(UUID userId, Set<UUID> confirmedWorkspaceIds);
}
