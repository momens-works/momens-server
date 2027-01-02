package works.momens.server.minsu;

import java.util.List;
import java.util.UUID;

public record SignalUrgencyInput(UUID workspaceId, UUID signalId, Signal signal) {

  public record Signal(
      String type, String title, String description, String impact, List<Evidence> evidence) {

    public Signal {
      evidence = List.copyOf(evidence);
    }
  }

  public record Evidence(String target, String change, String impact) {}
}
