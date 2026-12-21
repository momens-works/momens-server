package works.momens.server.web.source.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import works.momens.server.source.SourceRefDetail;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record WebSourceRefResponse(
    UUID id,
    UUID workspaceId,
    String sourceType,
    @Schema(nullable = true) UUID sourceConnectionId,
    String sourceObjectType,
    String sourceObjectId,
    @Schema(nullable = true) String sourceUrl,
    @Schema(nullable = true) String title,
    @Schema(nullable = true) String text,
    @Schema(nullable = true) String snippet,
    @Schema(nullable = true) String authorName,
    @Schema(nullable = true) String authorEmail,
    @Schema(nullable = true) Instant sourceCreatedAt,
    @Schema(nullable = true) Instant sourceUpdatedAt,
    String visibility,
    @Schema(nullable = true) String permissionKey,
    @Schema(nullable = true) UUID verifiedByUserId,
    @Schema(nullable = true) Instant verifiedAt,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Object> metadata,
    Instant createdAt,
    Instant updatedAt) {

  public static WebSourceRefResponse from(SourceRefDetail detail) {
    return new WebSourceRefResponse(
        detail.id(),
        detail.workspaceId(),
        detail.sourceType(),
        detail.sourceConnectionId(),
        detail.sourceObjectType(),
        detail.sourceObjectId(),
        detail.sourceUrl(),
        detail.title(),
        detail.text(),
        detail.snippet(),
        detail.authorName(),
        detail.authorEmail(),
        detail.sourceCreatedAt(),
        detail.sourceUpdatedAt(),
        detail.visibility(),
        detail.permissionKey(),
        detail.verifiedByUserId(),
        detail.verifiedAt(),
        detail.metadata(),
        detail.createdAt(),
        detail.updatedAt());
  }
}
