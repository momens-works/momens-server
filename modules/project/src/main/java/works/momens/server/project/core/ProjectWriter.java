package works.momens.server.project.core;

import java.util.List;
import java.util.UUID;

/** 생성 외에 프로젝트를 바꾸는 {@code project} 모듈의 public API입니다. 권한은 호출하는 쪽이 확인합니다. */
public interface ProjectWriter {

  /**
   * 전달한 필드만 바꿉니다. 겹친 수정은 차례로 처리하므로 서로 다른 필드의 변경은 모두 남고, 같은 필드는 나중에 처리한 값이 남습니다.
   *
   * <p>값이 모두 그대로면 {@code updated_at}을 바꾸지 않습니다.
   */
  ProjectDetail update(UpdateProjectCommand command);

  /**
   * 프로젝트의 소유자 목록을 전달한 목록으로 교체하고, 첫 번째 사용자를 {@code projects.owner_id}에 저장합니다.
   *
   * <p>목록의 모든 사용자가 워크스페이스 멤버여야 합니다. 기존 소유자라도 워크스페이스를 떠났으면 다시 지정할 수 없습니다. 목록과 첫 번째 사용자가 모두 그대로면
   * {@code updated_at}을 바꾸지 않습니다.
   */
  ProjectDetail changeOwners(UUID projectId, List<UUID> ownerUserIds);

  /**
   * 연결된 컨텍스트가 바뀐 것을 프로젝트의 수정으로 기록합니다. 호출자의 트랜잭션에 참여합니다.
   *
   * <p>{@code updated_at}만 갱신합니다. 태스크의 {@code markContextChanged}와 같습니다.
   */
  void markContextChanged(UUID projectId);
}
