package works.momens.server.minsu.query;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import works.momens.server.memory.ConfirmedMemoryDetail;
import works.momens.server.memory.ConfirmedMemoryReader;
import works.momens.server.memory.ConfirmedMemoryStatus;
import works.momens.server.minsu.MinsuQuery;
import works.momens.server.source.SourceRefReader;

@Service
@RequiredArgsConstructor
class DefaultMinsuQuery implements MinsuQuery {
  private final RetrievalClient retrieval;
  private final SourceRefReader refs;
  private final ConfirmedMemoryReader memories;
  private final QueryAnswerGenerator generator;

  @Override
  public Response search(UUID workspaceId, UUID userId, String query, int topK) {
    List<RetrievalClient.Hit> candidates =
        retrieval.search(workspaceId, userId, query, topK).stream()
            .filter(RetrievalClient.Hit::hasSharedEvidence)
            .toList();
    List<RetrievalClient.Hit> hits = visibleHits(workspaceId, candidates);
    List<Result> results = hits.stream().map(DefaultMinsuQuery::toResult).toList();
    List<Evidence> evidence =
        results.stream().flatMap(result -> result.evidence().stream()).distinct().toList();
    String answer = generator.answer(query, evidence);
    if (generator.enabled()
        && !hits.isEmpty()
        && visibleHits(workspaceId, hits).size() != hits.size()) {
      return new Response(query, null, List.of(), List.of());
    }
    return new Response(query, answer, results, evidence);
  }

  private List<RetrievalClient.Hit> visibleHits(UUID workspaceId, List<RetrievalClient.Hit> hits) {
    Set<UUID> ids =
        hits.stream().flatMap(hit -> hit.evidenceIds().stream()).collect(Collectors.toSet());
    Set<UUID> shared = refs.findSharedIds(workspaceId, ids);
    Set<UUID> memoryIds =
        hits.stream()
            .map(RetrievalClient.Hit::memoryId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    Map<UUID, Set<UUID>> activeEvidence =
        memories.findDetailsByIds(workspaceId, memoryIds).stream()
            .filter(memory -> ConfirmedMemoryStatus.ACTIVE.name().equals(memory.status()))
            .collect(
                Collectors.toMap(
                    ConfirmedMemoryDetail::id, memory -> new HashSet<>(memory.sourceRefIds())));
    return hits.stream()
        .filter(hit -> shared.containsAll(hit.evidenceIds()))
        .filter(hit ->
            hit.memoryId() == null
                ? !"SEARCH_RESULT_TYPE_MEMORY".equals(hit.resultType())
                : hit.evidenceIds().equals(activeEvidence.get(hit.memoryId())))
        .toList();
  }

  private static Result toResult(RetrievalClient.Hit hit) {
    return new Result(
        hit.memoryId(),
        hit.taskId(),
        hit.documentId(),
        strip(hit.resultType(), "SEARCH_RESULT_TYPE_"),
        hit.title(),
        hit.summary(),
        hit.score(),
        strip(hit.memoryType(), "MEMORY_TYPE_"),
        strip(hit.sourceType(), "SOURCE_TYPE_"),
        hit.evidence().stream()
            .map(ref ->
                new Evidence(
                    ref.sourceRefId(),
                    strip(ref.sourceType(), "SOURCE_TYPE_"),
                    ref.sourceUrl(),
                    ref.title(),
                    ref.snippet(),
                    ref.authorName(),
                    ref.sourceCreatedAt()))
            .toList());
  }

  private static String strip(String value, String prefix) {
    return value != null && value.startsWith(prefix) ? value.substring(prefix.length()) : value;
  }
}
