package works.momens.server.web.minsu.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import works.momens.server.minsu.MinsuQuery;

@Schema(description = "검색 결과와 인용 근거")
public record MinsuQueryResponse(
    String query,
    @Schema(description = "답변을 생성하지 못했거나 기능을 끈 경우 null입니다.", nullable = true) String answer,
    List<MinsuSearchResult> results,
    @Schema(description = "답변의 인용 번호와 같은 순서로 나열한 근거") List<MinsuEvidence> evidence) {
  public static MinsuQueryResponse from(MinsuQuery.Response response) {
    return new MinsuQueryResponse(
        response.query(),
        response.answer(),
        response.results().stream().map(MinsuSearchResult::from).toList(),
        response.evidence().stream().map(MinsuEvidence::from).toList());
  }

  public record MinsuSearchResult(
      @Schema(nullable = true) UUID memoryId,
      @Schema(nullable = true) UUID taskId,
      UUID documentId,
      String resultType,
      @Schema(nullable = true) String title,
      @Schema(nullable = true) String summary,
      double score,
      @Schema(nullable = true) String memoryType,
      @Schema(nullable = true) String sourceType,
      List<MinsuEvidence> evidence) {
    static MinsuSearchResult from(MinsuQuery.Result hit) {
      return new MinsuSearchResult(
          hit.memoryId(),
          hit.taskId(),
          hit.documentId(),
          hit.resultType(),
          hit.title(),
          hit.summary(),
          hit.score(),
          hit.memoryType(),
          hit.sourceType(),
          hit.evidence().stream().map(MinsuEvidence::from).toList());
    }
  }

  public record MinsuEvidence(
      UUID sourceRefId,
      @Schema(nullable = true) String sourceType,
      @Schema(nullable = true) String sourceUrl,
      @Schema(nullable = true) String title,
      @Schema(nullable = true) String snippet,
      @Schema(nullable = true) String authorName,
      @Schema(nullable = true, format = "date-time") String sourceCreatedAt) {
    static MinsuEvidence from(MinsuQuery.Evidence ref) {
      return new MinsuEvidence(
          ref.sourceRefId(),
          ref.sourceType(),
          ref.sourceUrl(),
          ref.title(),
          ref.snippet(),
          ref.authorName(),
          ref.sourceCreatedAt());
    }
  }
}
