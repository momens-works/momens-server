package works.momens.server.context;

import java.util.UUID;

public interface EntityRelationWriter {

  /**
   * 연결을 활성 상태로 만듭니다. 호출자의 트랜잭션에 참여합니다.
   *
   * <p>같은 (workspace, from, relation, to) 연결이 이미 살아 있으면 아무것도 하지 않고, 소프트 삭제돼 있으면 되살리며, 없을 때만 새로
   * 만듭니다. 같은 연결을 동시에 만들어도 활성 행은 하나만 남고, 모든 호출이 그 행의 식별자를 돌려받습니다.
   *
   * @return 활성 상태가 된 연결의 식별자
   */
  UUID link(EntityRelationCommand command);

  /**
   * 삭제되지 않은 연결을 소프트 삭제합니다. 호출자의 트랜잭션에 참여합니다.
   *
   * @return 연결을 삭제했으면 {@code true}, 삭제할 연결이 없었으면 {@code false}
   */
  boolean unlink(EntityRelationCommand command);
}
