package works.momens.server.web.decision.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import works.momens.server.project.decision.DecisionDetail;
import works.momens.server.project.decision.DecisionReversibility;

@Schema(description = "생성된 Decision")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WebDecisionResponse(
    UUID id,
    UUID projectId,
    String title,
    String context,
    @Schema(nullable = true) String alternatives,
    String rationale,
    @Schema(implementation = DecisionReversibility.class) String reversibility,
    UUID decisionMaker,
    Instant createdAt,
    Instant updatedAt) {
  public static WebDecisionResponse from(DecisionDetail decision) {
    return new WebDecisionResponse(
        decision.id(),
        decision.projectId(),
        decision.title(),
        decision.context(),
        decision.alternatives(),
        decision.rationale(),
        decision.reversibility(),
        decision.decisionMaker(),
        decision.createdAt(),
        decision.updatedAt());
  }
}
