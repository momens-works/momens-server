package works.momens.server.mobile.signal.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import works.momens.server.signal.SignalDetail;
import works.momens.server.signal.SignalType;

@Schema(description = "시그널 상세 응답")
public record SignalDetailResponse(
    UUID id,
    @Schema(description = "Signal 유형", implementation = SignalType.class, example = "risk")
        String type,
    String title,
    @Schema(description = "Signal 전체가 프로젝트에 미칠 영향 요약. 미생산 시 null입니다.", nullable = true)
        String impact,
    List<EvidenceResponse> evidence,
    @Schema(description = "민수 제안. 미생산 시 null입니다.", nullable = true) String minsuSuggestion,
    @Schema(
            description =
                "처리한 action입니다. 처리하지 않은 시그널은 null, 검토 완료한 시그널은 review, 작업으로 전환한 시그널은 convert_to_task입니다.",
            example = "review",
            nullable = true)
        String processedAction) {

  public record EvidenceResponse(
      UUID sourceRefId,
      @Schema(
              description = "원본 출처입니다(예: slack, github, figma, notion, file). 목록에 없는 값이 올 수 있습니다.",
              example = "figma")
          String source,
      @Schema(nullable = true) Instant occurredAt,
      Details details,
      @Schema(nullable = true) String sourceUrl) {}

  @Schema(name = "SignalEvidenceDetails", description = "근거 한 건에서 관찰한 대상·변화·영향")
  public record Details(
      @Schema(nullable = true, maxLength = 30) String target,
      @Schema(nullable = true, maxLength = 30) String change,
      @Schema(nullable = true, maxLength = 30) String impact) {}

  public static SignalDetailResponse from(SignalDetail detail) {
    return new SignalDetailResponse(
        detail.id(),
        detail.type(),
        detail.title(),
        detail.impact(),
        toEvidenceList(detail),
        detail.minsuSuggestion(),
        detail.processedAction());
  }

  private static List<EvidenceResponse> toEvidenceList(SignalDetail detail) {
    return detail.evidence().stream().map(SignalDetailResponse::toEvidence).toList();
  }

  private static EvidenceResponse toEvidence(SignalDetail.Evidence evidence) {
    return new EvidenceResponse(
        evidence.sourceRefId(),
        evidence.source(),
        evidence.occurredAt(),
        new Details(evidence.target(), evidence.change(), evidence.impact()),
        evidence.sourceUrl());
  }
}
