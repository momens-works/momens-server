package works.momens.server.web.source.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;
import works.momens.server.source.SourceSharingWriter;

@Schema(description = "공유 여부와 수집 대상 전체 교체")
public record ConfigureSourceSharingRequest(
    @NotNull
        @JsonDeserialize(using = ConsentDeserializer.class)
        @Schema(description = "워크스페이스 멤버에게 근거 공유를 허용할지 여부", example = "false")
        Boolean shareWithWorkspace,
    @Schema(description = "공유 시 시그널을 생성할 같은 워크스페이스의 활성 프로젝트") UUID signalProjectId,
    @Schema(description = "GitHub 관리자 권한이 있는 저장소. GitHub 공유 시 필수", example = "owner/name")
        String repository) {
  public SourceSharingWriter.Settings toSettings() {
    return new SourceSharingWriter.Settings(shareWithWorkspace, signalProjectId, repository);
  }
}

class ConsentDeserializer extends ValueDeserializer<Boolean> {
  @Override
  public Boolean deserialize(JsonParser parser, DeserializationContext context) {
    if (parser.hasToken(JsonToken.VALUE_TRUE)) return true;
    if (parser.hasToken(JsonToken.VALUE_FALSE)) return false;
    return (Boolean) context.handleUnexpectedToken(Boolean.class, parser);
  }
}
