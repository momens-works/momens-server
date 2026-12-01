package works.momens.server.minsu.digest;

import java.time.Duration;
import java.util.List;

final class SignalDigestTestSettings {

  static final MinsuSignalDigestProperties.Execution EXECUTION =
      new MinsuSignalDigestProperties.Execution(
          Duration.ofSeconds(2),
          Duration.ofSeconds(3),
          Duration.ofSeconds(4),
          2,
          List.of(Duration.ofSeconds(1)),
          2);

  private SignalDigestTestSettings() {}
}
