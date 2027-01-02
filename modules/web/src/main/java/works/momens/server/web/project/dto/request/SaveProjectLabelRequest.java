package works.momens.server.web.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "프로젝트 라벨 저장 요청")
public record SaveProjectLabelRequest(
    @Schema(description = "라벨 이름") @NotBlank @Size(max = 80) String name,
    @Schema(description = "표시 색상") @NotNull @Pattern(regexp = "#[0-9a-fA-F]{6}") String color) {}
