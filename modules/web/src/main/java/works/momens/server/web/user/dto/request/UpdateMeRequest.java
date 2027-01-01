package works.momens.server.web.user.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import works.momens.server.user.AvatarPreference;

@Schema(description = "프로필 수정 요청. 제공된(non-null) 필드만 갱신합니다.")
public record UpdateMeRequest(
    @Schema(description = "이름", example = "홍길동", maxLength = 255, nullable = true)
        @Size(max = 255)
        @Pattern(regexp = "(?U)[^\\S\\r\\n]*\\S.*")
        String name,
    @Schema(description = "직무", example = "Engineer", maxLength = 255, nullable = true)
        @Size(max = 255)
        String jobRole,
    @Schema(
            description =
                "프로필 사진과 이니셜 중 표시할 것. `initials`를 고르면 `/api/me`를 제외한 응답에서 이 사용자의 `avatar_url`이 null이거나 생략됩니다.")
        AvatarPreference avatarPreference) {}
