package works.momens.server.web.workspace.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "초대 인증번호 발송 응답")
public record SendInvitationVerificationCodeResponse(
    @Schema(description = "인증번호 만료 시각(UTC)") Instant expiresAt,
    @Schema(description = "인증번호 재발송 가능 시각(UTC)") Instant resendAvailableAt) {}
