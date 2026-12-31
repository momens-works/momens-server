package works.momens.server.web.minsu.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "워크스페이스 근거 검색")
public record MinsuQueryRequest(
    @NotBlank @Size(max = 2000) @Schema(description = "질문", example = "출시 일정은 언제인가요?") String query,
    @Min(1) @Max(50) @Schema(description = "최대 검색 결과 수", defaultValue = "10") Integer topK) {}
