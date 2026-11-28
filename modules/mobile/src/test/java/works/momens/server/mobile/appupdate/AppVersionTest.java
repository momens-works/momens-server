package works.momens.server.mobile.appupdate;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AppVersionTest {

  @Test
  @DisplayName("생략된 마이너·패치 자리는 0으로 해석한다")
  void treatsOmittedPartsAsZero() {
    assertThat(AppVersion.from("1")).contains(new AppVersion(1, 0, 0));
    assertThat(AppVersion.from("1.2")).contains(new AppVersion(1, 2, 0));
    assertThat(AppVersion.from("1.2.3")).contains(new AppVersion(1, 2, 3));
  }

  @ParameterizedTest
  @DisplayName("비어 있거나 형식이 잘못된 버전 문자열은 파싱하지 않는다")
  @NullAndEmptySource
  @ValueSource(
      strings = {"1.0.0.0", "1.0-beta", "1.0.0+5", "01.0", "1..0", "a.b", " 1.0", "1234567890"})
  void rejectsMalformedVersion(String value) {
    assertThat(AppVersion.from(value)).isEmpty();
  }

  @Test
  @DisplayName("버전의 각 자리를 문자열이 아닌 숫자로 비교한다")
  void comparesEachPartAsNumber() {
    AppVersion older = AppVersion.from("1.9").orElseThrow();
    AppVersion newer = AppVersion.from("1.10").orElseThrow();

    assertThat(older.isOlderThan(newer)).isTrue();
    assertThat(newer.isOlderThan(older)).isFalse();
    assertThat(AppVersion.from("1.0").orElseThrow().isOlderThan(new AppVersion(1, 0, 0))).isFalse();
  }
}
