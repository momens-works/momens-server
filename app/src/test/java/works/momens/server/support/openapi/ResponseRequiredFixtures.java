package works.momens.server.support.openapi;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** {@link ResponseRequiredCustomizerTest}가 스키마를 만드는 DTO. */
final class ResponseRequiredFixtures {

  private ResponseRequiredFixtures() {}

  record PlainResponse(String id, @Schema(nullable = true) String memoText) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record NonNullResponse(String id, @Schema(nullable = true) String memo, long version) {}

  record NonEmptyResponse(
      String id, @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> tags) {}

  record NestingResponse(NonNullResponse child) {}

  record SampleRequest(@NotNull String name, @Schema(nullable = true) String memo) {}

  record NonDefaultResponse(@JsonInclude(JsonInclude.Include.NON_DEFAULT) Set<String> ids) {}

  record Child(String id) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record NullableRefResponse(String id, @Schema(nullable = true) Child child) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record JspecifyNullableRefResponse(String id, @Nullable Child child) {}
}
