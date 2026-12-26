package works.momens.server.minsu;

import java.util.List;
import java.util.UUID;

public interface MinsuQuery {
  Response search(UUID workspaceId, UUID userId, String query, int topK);

  record Response(String query, String answer, List<Result> results, List<Evidence> evidence) {}

  record Result(
      UUID memoryId,
      UUID taskId,
      UUID documentId,
      String resultType,
      String title,
      String summary,
      double score,
      String memoryType,
      String sourceType,
      List<Evidence> evidence) {}

  record Evidence(
      UUID sourceRefId,
      String sourceType,
      String sourceUrl,
      String title,
      String snippet,
      String authorName,
      String sourceCreatedAt) {}
}
