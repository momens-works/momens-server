package works.momens.server.minsu.urgency;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import works.momens.server.minsu.SignalUrgency;
import works.momens.server.minsu.llm.LlmRequest;
import works.momens.server.minsu.llm.LlmResponseField;

@Component
class SignalUrgencyPrompt {

  static final String VERSION = "signal-urgency-v1";
  private static final String RESOURCE = "/prompts/signal-urgency-v1.txt";

  private static final List<LlmResponseField> RESPONSE_FIELDS =
      List.of(
          new LlmResponseField(
              "urgency",
              null,
              Arrays.stream(SignalUrgency.values()).map(SignalUrgency::value).toList()));

  private final String systemInstruction =
      loadInstruction()
          .replace(
              "{{urgencyMeanings}}",
              Arrays.stream(SignalUrgency.values())
                  .map(urgency -> "- " + urgency.value() + ": " + meaning(urgency))
                  .collect(Collectors.joining("\n")));

  /**
   * @param signalJson 접수할 때 저장한 Signal. 외부 문자열이므로 지시문에 넣지 않고 입력 데이터로만 전달합니다.
   */
  LlmRequest render(String signalJson) {
    return new LlmRequest(VERSION, systemInstruction, signalJson, RESPONSE_FIELDS);
  }

  private static String meaning(SignalUrgency urgency) {
    return switch (urgency) {
      case HIGH ->
          "a near deadline, a serious risk, or blocked work needs the team's attention now";
      case MEDIUM -> "should be reviewed in the normal course of work";
      case LOW -> "can wait without meaningful impact on the project";
    };
  }

  private static String loadInstruction() {
    try (InputStream input = SignalUrgencyPrompt.class.getResourceAsStream(RESOURCE)) {
      if (input == null) {
        throw new IllegalStateException("시그널 시급도 평가 프롬프트 리소스를 찾을 수 없습니다");
      }
      return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new IllegalStateException("시그널 시급도 평가 프롬프트 리소스를 읽을 수 없습니다", e);
    }
  }
}
