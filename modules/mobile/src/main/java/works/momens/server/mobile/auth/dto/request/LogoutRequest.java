package works.momens.server.mobile.auth.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(description = "로그아웃 요청")
public record LogoutRequest(
    @NotBlank @Schema(description = "폐기할 refresh token", example = "mF_9.B5f-4.1JqM")
        String refreshToken,
    @Schema(
            description = "로그아웃하는 기기의 Firebase Installation ID",
            example = "cXyZ1234567890AbCdEfGh",
            nullable = true)
        @Pattern(regexp = "\\s*\\S[\\s\\S]*")
        String firebaseInstallationId) {}
