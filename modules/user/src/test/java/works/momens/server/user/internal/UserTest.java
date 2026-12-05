package works.momens.server.user.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UserTest {

  @Test
  @DisplayName("모바일 온보딩을 다시 완료해도 처음 완료 시각을 유지한다")
  void completeMobileOnboardingKeepsFirstCompletedAt() {
    User user = User.builder().email("onboarding@momens.works").name("onboarding").build();

    user.completeMobileOnboarding();
    Instant firstCompletedAt = user.getMobileOnboardingCompletedAt();
    user.completeMobileOnboarding();

    assertThat(firstCompletedAt).isNotNull();
    assertThat(user.getMobileOnboardingCompletedAt()).isSameAs(firstCompletedAt);
  }
}
