package works.momens.server.web.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import works.momens.server.project.task.TaskStatus;

@Schema(description = "작업 상태 생성 요청")
public record CreateProjectStateRequest(
    @Schema(description = "상태 이름") @NotBlank @Size(max = 80) String name,
    @Schema(description = "표시 색상") @NotNull @Pattern(regexp = "#[0-9a-fA-F]{6}") String color,
    @Schema(description = "상태 그룹") @NotNull TaskStatus status) {}
