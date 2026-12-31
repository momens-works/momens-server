package works.momens.server.auth.internal.apple;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class AppleUserNameTest {

  @ParameterizedTest
  @DisplayName("한글 이름은 성과 이름을 붙여 사용하고 그 외의 이름은 이름과 성 순서로 표기하며, 누락되었거나 유효하지 않은 이름은 사용하지 않는다")
  @MethodSource("userJsonAndName")
  void combinesNameOrLeavesItBlank(String userJson, String expected) {
    assertThat(AppleUserName.from(userJson).value()).isEqualTo(expected);
  }

  static Stream<Arguments> userJsonAndName() {
    return Stream.of(
        argumentSet("hangul", user("길동", "홍"), "홍길동"),
        argumentSet("latin", user("John", "Appleseed"), "John Appleseed"),
        argumentSet("first name only", "{\"name\":{\"firstName\":\"John\"}}", "John"),
        argumentSet("missing", null, ""),
        argumentSet("malformed JSON", "{\"name\":", ""),
        argumentSet("longer than 255 characters", user("a".repeat(255), "b"), ""));
  }

  private static String user(String firstName, String lastName) {
    return "{\"name\":{\"firstName\":\"%s\",\"lastName\":\"%s\"}}".formatted(firstName, lastName);
  }
}
