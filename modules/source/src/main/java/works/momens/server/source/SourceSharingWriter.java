package works.momens.server.source;

import java.util.UUID;

/** 연결 공유와 시그널 대상 프로젝트, GitHub 수집 대상을 한 번에 교체합니다. */
public interface SourceSharingWriter {
  record Settings(boolean shareWithWorkspace, UUID signalProjectId, String repository) {}

  /** 외부 검증이 필요할 수 있어 트랜잭션 밖에서 호출합니다. */
  void configure(UUID workspaceId, UUID connectionId, UUID userId, Settings settings);
}
