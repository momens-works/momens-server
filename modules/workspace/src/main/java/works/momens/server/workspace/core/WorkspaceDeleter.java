package works.momens.server.workspace.core;

/**
 * 워크스페이스를 복구할 수 없게 삭제합니다.
 *
 * <p>워크스페이스에 속한 데이터는 {@code workspaces}를 참조하는 외래 키의 {@code ON DELETE CASCADE}로 함께 지워집니다. 새 테이블에
 * {@code workspace_id}를 둘 때 이 외래 키가 없으면 삭제한 뒤에도 행이 남습니다.
 *
 * <p>외부 서비스에 등록한 webhook은 지우지 않으므로 호출하는 쪽에서 {@code SourceConnectionWriter}로 정리합니다.
 */
public interface WorkspaceDeleter {

  /**
   * 삭제와 같은 트랜잭션에서 {@code workspace.deleted} 이벤트를 남깁니다.
   *
   * <p>{@code ownerUserId}가 owner가 아니면 {@code AUTH_FORBIDDEN}을 던집니다. 호출하는 쪽에서 확인한 뒤에도 소유권 이전이 먼저
   * 커밋될 수 있어 삭제할 때 다시 확인합니다.
   */
  void delete(DeleteWorkspaceCommand command);
}
