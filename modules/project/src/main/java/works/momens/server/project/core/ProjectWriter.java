package works.momens.server.project.core;

import java.util.UUID;

/** 생성 외에 프로젝트를 바꾸는 {@code project} 모듈의 public API입니다. 권한은 호출하는 쪽이 확인합니다. */
public interface ProjectWriter {

  /**
   * 연결된 컨텍스트가 바뀐 것을 프로젝트의 수정으로 기록합니다. 호출자의 트랜잭션에 참여합니다.
   *
   * <p>{@code updated_at}만 갱신하고 {@code version}은 올리지 않습니다. 태스크의 {@code markContextChanged}와 같습니다.
   */
  void markContextChanged(UUID projectId);
}
