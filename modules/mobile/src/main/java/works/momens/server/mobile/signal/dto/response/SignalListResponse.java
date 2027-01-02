package works.momens.server.mobile.signal.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import works.momens.server.signal.SignalListPage;
import works.momens.server.signal.SignalSummary;
import works.momens.server.signal.SignalType;

@Schema(description = "Signal 목록 응답")
public record SignalListResponse(
    @Schema(description = "카드 헤더 제목") String title,
    @Schema(description = "카드 헤더 설명") String description,
    @Schema(description = "프로젝트의 전체 미처리 Signal 수입니다. 조회 조건과 페이지 크기의 영향을 받지 않습니다.")
        long unprocessedCount,
    @Schema(description = "프로젝트에서 검토 완료하거나 작업으로 전환한 전체 Signal 수입니다. 조회 조건과 페이지 크기의 영향을 받지 않습니다.")
        long reviewedCount,
    @Schema(description = "요청한 처리 상태의 Signal 목록. 없으면 빈 배열입니다.") List<SignalItem> signals,
    @Schema(description = "다음 페이지의 cursor입니다. 다음 페이지가 없으면 `null`로 포함됩니다.", nullable = true)
        String nextCursor) {

  private static final String TITLE = "오늘 확인해야 할 시그널";
  private static final String DESCRIPTION = "프로젝트의 의사결정에 영향을 줄 수 있는 변화입니다.";

  @Schema(description = "Signal 목록 카드 한 건")
  public record SignalItem(
      @Schema(description = "Signal 식별자") UUID id,
      @Schema(description = "Signal 유형", implementation = SignalType.class, example = "risk")
          String type,
      @Schema(description = "제목") String title,
      @Schema(description = "프로젝트에 미칠 영향 요약. 미생산 시 null입니다.", nullable = true) String impact,
      @Schema(description = "민수 제안. 미생산 시 null입니다.", nullable = true) String minsuSuggestion,
      @Schema(description = "Signal이 생성된 시각입니다. 목록의 정렬 기준과 같습니다.") Instant createdAt,
      @Schema(
              description =
                  "근거의 출처를 표시 순서대로 중복 없이 담습니다(예: slack, github, figma, notion, file). 근거가 없으면 빈 배열이며,"
                      + " 목록에 없는 값이 올 수 있습니다.",
              example = "[\"slack\", \"figma\"]")
          List<String> sources,
      @Schema(description = "근거 수입니다. 상세 조회의 근거 수와 같습니다.") int evidenceCount) {}

  public static SignalListResponse from(SignalListPage page) {
    return new SignalListResponse(
        TITLE,
        DESCRIPTION,
        page.unprocessedCount(),
        page.reviewedCount(),
        page.items().stream().map(SignalListResponse::toItem).toList(),
        page.nextCursor());
  }

  private static SignalItem toItem(SignalListPage.Item item) {
    SignalSummary signal = item.summary();
    return new SignalItem(
        signal.id(),
        signal.type(),
        signal.title(),
        signal.impact(),
        signal.minsuSuggestion(),
        item.createdAt(),
        item.sources(),
        item.evidenceCount());
  }
}
