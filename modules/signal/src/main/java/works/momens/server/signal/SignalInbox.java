package works.momens.server.signal;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public interface SignalInbox {
  WebSignalPage list(UUID projectId, UUID userId, String state, String q, String cursor, int limit);

  WebSignal detail(UUID signalId, UUID userId);

  WebSignalPage forTask(UUID taskId, UUID userId);

  Map<UUID, Long> counts(UUID workspaceId, Collection<UUID> taskIds);

  record WebSignalPage(
      List<WebSignal> signals,
      long pendingCount,
      long processedCount,
      @Schema(nullable = true) @Nullable String nextCursor) {}

  record WebSignal(
      UUID id,
      UUID projectId,
      @Schema(implementation = SignalType.class) String type,
      String title,
      String description,
      @Nullable String impact,
      @Schema(nullable = true) @Nullable String minsuSuggestion,
      @Schema(nullable = true) @Nullable Instant occurredAt,
      Instant createdAt,
      List<WebSignalEvidence> evidence,
      @Nullable WebSignalAction action) {}

  record WebSignalEvidence(
      String source,
      UUID sourceRefId,
      @Schema(nullable = true) @Nullable String sourceUrl,
      @Schema(nullable = true) @Nullable Instant occurredAt,
      @Nullable String target,
      @Nullable String change,
      @Nullable String impact) {}

  record WebSignalAction(
      UUID id,
      String type,
      UUID processedByUserId,
      Instant processedAt,
      @Schema(nullable = true) @Nullable UUID taskId,
      @Schema(nullable = true) @Nullable String taskTitle,
      @Schema(nullable = true) @Nullable String taskLabel) {}
}
