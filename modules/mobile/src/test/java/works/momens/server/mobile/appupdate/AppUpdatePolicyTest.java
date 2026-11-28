package works.momens.server.mobile.appupdate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AppUpdatePolicyTest {

  private final AppUpdatePolicy policy =
      new AppUpdatePolicy(
          Map.of(
              AppPlatform.ANDROID, new AppVersion(1, 2, 0),
              AppPlatform.IOS, new AppVersion(2, 0, 0)));

  @Test
  @DisplayName("플랫폼별 최소 버전보다 낮을 때만 업데이트가 필요하다고 판단한다")
  void requiresUpdateOnlyBelowMinimumVersionOfPlatform() {
    assertThat(policy.isUpdateRequired(AppPlatform.ANDROID, new AppVersion(1, 1, 9))).isTrue();
    assertThat(policy.isUpdateRequired(AppPlatform.ANDROID, new AppVersion(1, 2, 0))).isFalse();
    assertThat(policy.isUpdateRequired(AppPlatform.ANDROID, new AppVersion(1, 10, 0))).isFalse();
    assertThat(policy.isUpdateRequired(AppPlatform.IOS, new AppVersion(1, 10, 0))).isTrue();
  }

  @Test
  @DisplayName("최소 버전이 없는 플랫폼이 있으면 정책 생성을 거부한다")
  void rejectsMissingMinimumVersionOfAnyPlatform() {
    assertThatThrownBy(
            () -> new AppUpdatePolicy(Map.of(AppPlatform.ANDROID, new AppVersion(1, 0, 0))))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
