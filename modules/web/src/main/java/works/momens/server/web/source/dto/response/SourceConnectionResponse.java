package works.momens.server.web.source.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import works.momens.server.source.SourceConnectionDetail;
import works.momens.server.source.SourceConnectionStatus;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SourceConnectionResponse(
    UUID id,
    UUID workspaceId,
    String sourceType,
    @Schema(implementation = SourceConnectionStatus.class) String status,
    @Schema(nullable = true) String externalWorkspaceId,
    @Schema(nullable = true) String externalWorkspaceName,
    @Schema(nullable = true) UUID connectedByUserId,
    @Schema(nullable = true) Instant connectedAt,
    @Schema(nullable = true) Instant lastSyncedAt,
    @Schema(nullable = true) Instant disabledAt,
    @Schema(nullable = true) Instant resyncRequestedAt,
    long capturesReadCount,
    long candidatesExtractedCount,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Object> metadata,
    Instant createdAt,
    Instant updatedAt) {

  public static SourceConnectionResponse from(SourceConnectionDetail detail) {
    return new SourceConnectionResponse(
        detail.id(),
        detail.workspaceId(),
        detail.sourceType(),
        detail.status(),
        detail.externalWorkspaceId(),
        detail.externalWorkspaceName(),
        detail.connectedByUserId(),
        detail.connectedAt(),
        detail.lastSyncedAt(),
        detail.disabledAt(),
        detail.resyncRequestedAt(),
        detail.capturesReadCount(),
        detail.candidatesExtractedCount(),
        detail.metadata(),
        detail.createdAt(),
        detail.updatedAt());
  }
}
