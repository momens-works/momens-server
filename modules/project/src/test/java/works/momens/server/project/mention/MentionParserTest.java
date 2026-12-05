package works.momens.server.project.mention;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import works.momens.server.common.api.FieldValidationDetails;
import works.momens.server.common.api.FieldValidationException;

/**
 * 멘션 판정을 FE와 공유하는 테스트 벡터 파일(docs/spec/task-mention-vectors.json)로 검증합니다. 파일 경로는 빌드가 시스템 프로퍼티로
 * 전달합니다.
 */
class MentionParserTest {

  private static final String VECTORS_PATH_PROPERTY = "momens.task-mention-vectors.path";

  static Stream<Arguments> vectors() {
    String path = System.getProperty(VECTORS_PATH_PROPERTY);
    assertThat(path).as(VECTORS_PATH_PROPERTY + " 시스템 프로퍼티가 필요합니다").isNotBlank();
    JsonNode vectors = new ObjectMapper().readTree(Path.of(path).toFile()).get("vectors");
    return vectors.valueStream().map(vector -> Arguments.of(vector.get("name").asString(), vector));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("vectors")
  @DisplayName("공유 테스트 벡터의 입력마다 기대한 사용자를 추출하거나 거부한다")
  void matchesSharedVector(String name, JsonNode vector) {
    String markdown = vector.get("markdown").asString();
    if (vector.path("invalid").asBoolean(false)) {
      assertThatThrownBy(() -> MentionParser.extract(markdown, "body"))
          .isInstanceOf(FieldValidationException.class);
      return;
    }
    List<UUID> expected =
        vector.get("mentions").valueStream().map(id -> UUID.fromString(id.asString())).toList();

    assertThat(MentionParser.extract(markdown, "body")).containsExactlyElementsOf(expected);
  }

  @Test
  @DisplayName("본문이 null이면 빈 집합을 반환한다")
  void returnsEmptyForNull() {
    assertThat(MentionParser.extract(null, "body")).isEmpty();
  }

  @Test
  @DisplayName("UUID 형식이 잘못되면 본문을 보낸 요청 필드의 검증 오류로 거부한다")
  void rejectsInvalidUuidWithRequestField() {
    assertThatThrownBy(() -> MentionParser.extract("[@홍길동](momens://user/abc)", "description"))
        .isInstanceOfSatisfying(
            FieldValidationException.class,
            exception ->
                assertThat(((FieldValidationDetails) exception.getDetails()).fields())
                    .extracting(FieldValidationDetails.FieldViolation::field)
                    .containsExactly("description"));
  }
}
