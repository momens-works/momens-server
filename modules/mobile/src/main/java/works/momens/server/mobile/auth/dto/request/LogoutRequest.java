package works.momens.server.mobile.auth.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(description = "로그아웃 요청")
public record LogoutRequest(
    @NotBlank @Schema(description = "폐기할 refresh token", example = "mF_9.B5f-4.1JqM")
        String refreshToken,
    @Schema(
            description =
                "로그아웃하는 기기의 Firebase Installation ID. 보내면 refresh token의 사용자가 소유한 이 설치의 push 연결도 해제합니다.",
            example = "cXyZ1234567890AbCdEfGh",
            nullable = true)
        @Pattern(regexp = "(?U).*\\S.*")
        String firebaseInstallationId) {}
