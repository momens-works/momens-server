package works.momens.server.web.workspace.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "초대 수락 요청")
public record AcceptInvitationRequest(
    @Schema(description = "초대 링크에 포함된 토큰") String token,
    @Schema(
            description = "초대받은 이메일로 발송된 인증번호입니다. 로그인한 계정의 이메일과 초대받은 이메일이 일치하지 않는 경우에만 필요합니다.",
            nullable = true)
        String verificationCode) {}
