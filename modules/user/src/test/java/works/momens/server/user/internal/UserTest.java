package works.momens.server.user.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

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

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = " ")
  @DisplayName("사용자 생성 시 이름이 없거나 공백이면 이메일을 이름으로 저장한다")
  void usesEmailAsNameWhenNameIsBlank(String name) {
    User user = User.builder().email("blank-name@momens.works").name(name).build();

    assertThat(user.getName()).isEqualTo("blank-name@momens.works");
  }
}
