package works.momens.server.web.project.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "작업 상태 수정 요청")
public record EditProjectStateRequest(
    @Schema(description = "상태 이름") @Size(max = 80) String name,
    @Schema(description = "표시 색상") @Pattern(regexp = "#[0-9a-fA-F]{6}") String color,
    @Schema(description = "그룹 안에서 0부터 시작하는 순서") @Min(0) Integer position,
    @Schema(description = "true이면 새 작업의 기본 상태로 지정합니다.") @JsonProperty("is_default") @AssertTrue
        Boolean isDefault) {}
