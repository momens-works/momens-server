package works.momens.server.minsu;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SignalDigestInput(
    UUID workspaceId,
    UUID projectId,
    Instant coveredFrom,
    Instant coveredTo,
    List<Signal> signals) {

  public SignalDigestInput {
    signals = List.copyOf(signals);
  }

  public record Signal(String type, String title, String description, String impact) {}
}
