package works.momens.server.mobile.user.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.Set;
import java.util.UUID;

@Schema(name = "MobileDeleteAccountRequest", description = "회원 탈퇴 요청")
public record DeleteAccountRequest(
    @NotNull
        @Schema(
            description =
                "함께 삭제하는 데 사용자가 동의한 워크스페이스의 식별자. 탈퇴 확인 응답의 `workspaces_to_delete`가 비어 있으면 빈 배열")
        Set<@NotNull UUID> confirmedWorkspaceIds) {}
