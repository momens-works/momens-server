package works.momens.server.minsu.query;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import works.momens.server.minsu.MinsuQuery;
import works.momens.server.source.SourceRefReader;

@Service
@RequiredArgsConstructor
class DefaultMinsuQuery implements MinsuQuery {
  private final RetrievalClient retrieval;
  private final SourceRefReader refs;
  private final QueryAnswerGenerator generator;

  @Override
  public Response search(UUID workspaceId, UUID userId, String query, int topK) {
    List<RetrievalClient.Hit> hits =
        retrieval.search(workspaceId, userId, query, topK).stream()
            .filter(hit ->
                hit.evidence() != null
                    && !hit.evidence().isEmpty()
                    && hit.evidence().stream().allMatch(RetrievalClient.Snippet::isShared))
            .toList();
    Set<UUID> ids =
        hits.stream()
            .flatMap(hit -> hit.evidence().stream())
            .map(RetrievalClient.Snippet::sourceRefId)
            .collect(Collectors.toSet());
    Set<UUID> shared = refs.findSharedIds(workspaceId, ids);
    // 제목과 요약에도 철회된 근거의 내용이 포함될 수 있어 결과 단위로 제외합니다.
    List<Result> results =
        hits.stream()
            .filter(
                hit -> hit.evidence().stream().allMatch(ref -> shared.contains(ref.sourceRefId())))
            .map(DefaultMinsuQuery::toResult)
            .toList();
    List<Evidence> evidence =
        results.stream().flatMap(result -> result.evidence().stream()).distinct().toList();
    String answer = generator.answer(query, evidence);
    // 모델 호출 사이 공유가 철회되면 생성된 답변과 그 근거를 함께 폐기합니다.
    if (generator.enabled()
        && !shared.isEmpty()
        && !refs.findSharedIds(workspaceId, shared).equals(shared)) {
      return new Response(query, null, List.of(), List.of());
    }
    return new Response(query, answer, results, evidence);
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
