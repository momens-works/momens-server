package works.momens.server.minsu.digest;

import java.time.Duration;
import java.util.List;
import works.momens.server.minsu.llm.LlmExecutionProperties;

final class SignalDigestTestSettings {

  static final LlmExecutionProperties EXECUTION =
      new LlmExecutionProperties(
          Duration.ofSeconds(2),
          Duration.ofSeconds(3),
          Duration.ofSeconds(4),
          2,
          List.of(Duration.ofSeconds(1)),
          2);

  private SignalDigestTestSettings() {}
}
