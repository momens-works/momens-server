package works.momens.server.web.workspace.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import works.momens.server.web.workspace.WorkspaceMemberView;
import works.momens.server.workspace.membership.WorkspaceRole;

@Schema(description = "워크스페이스 멤버")
public record WorkspaceMemberResponse(
    @Schema(description = "사용자 식별자") UUID id,
    @Schema(description = "이메일") String email,
    @Schema(description = "이름") String name,
    @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(
            description = "프로필 사진 URL. 사진이 없거나 이니셜로 표시하기를 고른 사용자이면 생략됩니다.",
            example = "https://cdn.momens.works/avatars/abc.png",
            nullable = true)
        String avatarUrl,
    @Schema(description = "워크스페이스 권한", implementation = WorkspaceRole.class) String role,
    @Schema(description = "멤버로 등록된 시각") Instant createdAt,
    @Schema(description = "멤버십이 마지막으로 변경된 시각") Instant updatedAt) {

  public static WorkspaceMemberResponse from(WorkspaceMemberView view) {
    return new WorkspaceMemberResponse(
        view.userId(),
        view.email(),
        view.name(),
        view.avatarUrl(),
        view.role(),
        view.createdAt(),
        view.updatedAt());
  }
}
