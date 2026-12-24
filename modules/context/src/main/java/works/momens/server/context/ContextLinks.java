package works.momens.server.context;

import java.util.List;
import java.util.UUID;

/**
 * 프로젝트나 마일스톤에 연결된 메모리, source-ref, 관련 프로젝트의 식별자입니다. 각 목록은 처음 연결한 시각 내림차순이며, 해제했다가 다시 연결해도 순서는 바뀌지
 * 않습니다.
 */
public record ContextLinks(List<UUID> memoryIds, List<UUID> sourceRefIds, List<UUID> projectIds) {}
