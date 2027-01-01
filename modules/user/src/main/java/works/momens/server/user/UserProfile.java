package works.momens.server.user;

import java.time.Instant;
import java.util.UUID;

/**
 * 사용자 프로필입니다.
 *
 * <p>{@code storedAvatarUrl}은 {@code avatarPreference}와 관계없이 저장된 사진입니다. 본인의 프로필 설정이 아닌 화면에 사진을 내려줄
 * 때는 {@link #visibleAvatarUrl()}을 사용합니다.
 *
 * <p>{@code deleted}이면 탈퇴한 사용자이며 이름, 이메일, 직무, 사진이 {@code null}입니다.
 */
public record UserProfile(
    UUID id,
    String email,
    String name,
    String jobRole,
    String storedAvatarUrl,
    AvatarPreference avatarPreference,
    Instant createdAt,
    Instant updatedAt,
    boolean deleted) {

  /** 화면에 표시할 사진을 반환합니다. 이니셜을 고른 사용자이거나 사진이 없으면 {@code null}입니다. */
  public String visibleAvatarUrl() {
    return avatarPreference == AvatarPreference.INITIALS ? null : storedAvatarUrl;
  }
}
