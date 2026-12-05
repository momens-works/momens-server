package works.momens.server.minsu;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface SignalDigestReader {

  /**
   * 요약 대상 시간 범위가 정확히 일치하는 요약 문단을 조회합니다. 워크스페이스 멤버십 검사는 호출자가 수행해야 합니다.
   *
   * <p>재생성 중이거나 재생성에 실패한 경우에도 마지막으로 생성에 성공한 요약 문단을 반환합니다.
   */
  Optional<String> findByCoveredRange(
      UUID workspaceId, UUID projectId, Instant coveredFrom, Instant coveredTo);
}
