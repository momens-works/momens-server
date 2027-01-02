package works.momens.server.mobile.signal.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import works.momens.server.signal.SignalActionResult;

@Schema(description = "review 처리 결과")
public record ReviewResponse(Signal signal) {

  @Schema(name = "ReviewSignal")
  public record Signal(
      UUID id,
      @Schema(description = "처리한 action", _const = "review", example = "review") String action) {}

  public static ReviewResponse from(SignalActionResult result) {
    return new ReviewResponse(new Signal(result.signalId(), result.actionType()));
  }
}
