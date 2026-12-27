package works.momens.server.auth.presentation.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Apple 계정 변경 알림 요청")
public record AppleAccountNotificationRequest(
    @NotBlank
        @Schema(
            description = "Apple이 서명한 JWT입니다. 알림 유형, 알림 발생 시각, Apple 사용자 식별자를 포함합니다.",
            example = "eyJraWQiOiJXNldjT0tC...")
        String payload) {}
