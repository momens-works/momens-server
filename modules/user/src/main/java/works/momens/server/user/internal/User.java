package works.momens.server.user.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;
import works.momens.server.common.persistence.BaseEntity;
import works.momens.server.user.AvatarPreference;

/**
 * 탈퇴하면 개인정보를 비우고 행은 남깁니다.
 *
 * <p>바뀐 컬럼만 UPDATE합니다. 모든 컬럼을 쓰면 탈퇴 전에 읽은 엔티티를 저장할 때 {@code deleted_at}까지 되돌려 CHECK 제약이 막지 못합니다.
 */
@Getter
@Entity
@DynamicUpdate
@Table(name = "users")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class User extends BaseEntity {

  private String email;

  private String name;

  @Column(name = "avatar_url")
  private String avatarUrl;

  @Convert(converter = AvatarPreferenceAttributeConverter.class)
  @Column(name = "avatar_preference", nullable = false)
  private AvatarPreference avatarPreference = AvatarPreference.PHOTO;

  @Column(name = "job_role")
  private String jobRole;

  @Column(name = "mobile_onboarding_completed_at")
  private Instant mobileOnboardingCompletedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  @Builder
  private User(String email, String name, String avatarUrl, String jobRole) {
    this.email = email;
    this.name = name == null || name.isBlank() ? email : name;
    this.avatarUrl = avatarUrl;
    this.jobRole = jobRole;
  }

  void refreshLoginProfile(String email, String avatarUrl) {
    this.email = email;
    this.avatarUrl = avatarUrl;
  }

  /** 프로필 부분 수정. {@code null} 필드는 변경하지 않습니다(job_role 비우기는 미지원). */
  void updateProfile(String name, String jobRole, AvatarPreference avatarPreference) {
    if (name != null) {
      this.name = name;
    }
    if (jobRole != null) {
      this.jobRole = jobRole;
    }
    if (avatarPreference != null) {
      this.avatarPreference = avatarPreference;
    }
  }

  /** 모바일 앱 온보딩 완료를 기록합니다. 이미 온보딩을 완료한 경우 최초 완료 시각을 유지합니다. */
  void completeMobileOnboarding() {
    if (isMobileOnboardingCompleted()) {
      return;
    }
    this.mobileOnboardingCompletedAt = Instant.now();
  }

  void delete(Instant deletedAt) {
    this.email = null;
    this.name = null;
    this.avatarUrl = null;
    this.avatarPreference = AvatarPreference.PHOTO;
    this.jobRole = null;
    this.mobileOnboardingCompletedAt = null;
    this.deletedAt = deletedAt;
  }

  boolean isDeleted() {
    return deletedAt != null;
  }

  boolean isMobileOnboardingCompleted() {
    return mobileOnboardingCompletedAt != null;
  }
}
