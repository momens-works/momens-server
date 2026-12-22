package works.momens.server.user;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Optional;

/** 사용자가 자신을 프로필 사진과 이니셜 중 무엇으로 표시할지 고른 값입니다. */
public enum AvatarPreference {
  PHOTO("photo"),
  INITIALS("initials");

  private final String value;

  AvatarPreference(String value) {
    this.value = value;
  }

  public static Optional<AvatarPreference> from(String value) {
    for (AvatarPreference preference : values()) {
      if (preference.value.equals(value)) {
        return Optional.of(preference);
      }
    }
    return Optional.empty();
  }

  @JsonValue
  public String value() {
    return value;
  }
}
