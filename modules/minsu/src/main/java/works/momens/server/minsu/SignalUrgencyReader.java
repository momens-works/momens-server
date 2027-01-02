package works.momens.server.minsu;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

public interface SignalUrgencyReader {

  /** 평가가 끝난 Signal의 시급도를 조회합니다. 평가 전이거나 평가에 실패한 Signal은 결과에 없습니다. 워크스페이스 멤버십 검사는 호출자가 수행해야 합니다. */
  Map<UUID, SignalUrgency> findBySignalIds(UUID workspaceId, Collection<UUID> signalIds);
}
