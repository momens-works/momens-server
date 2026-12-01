package works.momens.server.minsu.digest;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.stereotype.Component;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.minsu.llm.LlmRequest;
import works.momens.server.minsu.llm.LlmResponseField;
import works.momens.server.minsu.llm.MinsuJson;

@Component
class SignalDigestPrompt {

  static final String VERSION = "signal-digest-v1";
  static final int SUMMARY_MAX_LENGTH = 500;
  private static final String RESOURCE = "/prompts/signal-digest-v1.txt";

  private static final List<LlmResponseField> RESPONSE_FIELDS =
      List.of(
          new LlmResponseField(
              "summary",
              "One Korean paragraph of at most " + SUMMARY_MAX_LENGTH + " characters",
              List.of()));

  private final MinsuJson json;
  private final String systemInstruction;

  SignalDigestPrompt(MinsuJson json) {
    this.json = json;
    this.systemInstruction =
        loadInstruction().replace("{{summaryMaxLength}}", String.valueOf(SUMMARY_MAX_LENGTH));
  }

  LlmRequest render(List<SignalDigestInput.Signal> signals) {
    List<SignalData> data =
        signals.stream()
            .map(signal ->
                new SignalData(
                    trimToNull(signal.type()),
                    trimToNull(signal.title()),
                    trimToNull(signal.description()),
                    trimToNull(signal.impact())))
            .toList();
    return new LlmRequest(
        VERSION, systemInstruction, json.write(new InputData(data)), RESPONSE_FIELDS);
  }

  private static String loadInstruction() {
    try (InputStream input = SignalDigestPrompt.class.getResourceAsStream(RESOURCE)) {
      if (input == null) {
        throw new IllegalStateException("시그널 요약 문단 생성 프롬프트 리소스를 찾을 수 없습니다");
      }
      return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new IllegalStateException("시그널 요약 문단 생성 프롬프트 리소스를 읽을 수 없습니다", e);
    }
  }

  private static String trimToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.strip();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private record InputData(List<SignalData> signals) {}

  private record SignalData(String type, String title, String description, String impact) {}
}
