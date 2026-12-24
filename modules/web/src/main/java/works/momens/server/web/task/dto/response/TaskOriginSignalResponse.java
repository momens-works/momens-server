package works.momens.server.web.task.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import works.momens.server.signal.SignalReader;
import works.momens.server.signal.SignalType;

@Schema(description = "작업을 만든 Signal")
public record TaskOriginSignalResponse(
    @Schema(description = "Signal 식별자") UUID id,
    @Schema(description = "Signal 유형", implementation = SignalType.class, example = "decision")
        String type,
    @Schema(description = "제목", example = "앱 심사 제출 담당 논의") String title) {

  public static TaskOriginSignalResponse from(SignalReader.Snapshot signal) {
    return new TaskOriginSignalResponse(signal.id(), signal.type(), signal.title());
  }
}
