package works.momens.server.web.user.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.Set;
import java.util.UUID;

@Schema(name = "DeleteAccountRequest", description = "회원 탈퇴 요청")
public record DeleteAccountRequest(
    @NotNull
        @Schema(
            description = "사용자가 탈퇴하겠다고 확인한 계정의 식별자. 로그인한 계정과 다르면 거부",
            example = "5d2f7f3a-5db1-4f2c-8b9e-13607dd1f5e8")
        UUID userId,
    @NotNull
        @Schema(
            description =
                "함께 삭제하는 데 사용자가 동의한 워크스페이스의 식별자. 탈퇴 확인 응답의 `workspaces_to_delete`가 비어 있으면 빈 배열")
        Set<@NotNull UUID> confirmedWorkspaceIds) {}
