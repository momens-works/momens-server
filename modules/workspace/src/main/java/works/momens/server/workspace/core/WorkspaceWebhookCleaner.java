package works.momens.server.workspace.core;

import java.util.UUID;

/**
 * 삭제할 워크스페이스가 외부 서비스에 등록한 webhook을 정리합니다.
 *
 * <p>{@code workspace}는 {@code source}를 참조할 수 없으므로 인터페이스를 여기에 두고 {@code source}가 구현합니다.
 */
public interface WorkspaceWebhookCleaner {

  /**
   * 호출자의 트랜잭션이 commit된 뒤 webhook 삭제를 시도합니다. 이 요청이 실패해도 워크스페이스 삭제는 유지됩니다.
   *
   * <p>정리에 필요한 token이 워크스페이스와 함께 지워지므로 삭제하기 전에 호출해야 합니다. token을 읽다가 DB 오류가 나면 호출자의 트랜잭션도 롤백됩니다.
   */
  void deleteAfterCommit(UUID workspaceId);
}
