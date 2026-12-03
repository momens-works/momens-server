package works.momens.server.project.mention;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.FieldValidationDetails;
import works.momens.server.common.api.FieldValidationException;

/** 멘션 표기 계약(docs/spec/task-mentions.md)의 테스트 벡터입니다. 스펙의 벡터 표와 같은 입력을 검증합니다. */
class MentionParserTest {

  private static final String ALICE = "0b5e7a4c-3f1d-4c2a-9e8b-1a2b3c4d5e6f";
  private static final String BOB = "7c9d1e2f-4a5b-4c6d-8e7f-9a0b1c2d3e4f";

  @Test
  @DisplayName("canonical 표기의 사용자 식별자를 추출한다")
  void extractsCanonicalMention() {
    assertThat(MentionParser.extract("[@홍길동](momens://user/" + ALICE + ") 확인 부탁드려요", "body"))
        .containsExactly(UUID.fromString(ALICE));
  }

  @Test
  @DisplayName("여러 사용자를 본문 순서대로 중복 없이 추출한다")
  void extractsDistinctMentionsInOrder() {
    String markdown =
        "[@밥](momens://user/"
            + BOB
            + ") [@홍길동](momens://user/"
            + ALICE
            + ") 다시 [@밥](momens://user/"
            + BOB
            + ")";

    assertThat(MentionParser.extract(markdown, "body"))
        .containsExactly(UUID.fromString(BOB), UUID.fromString(ALICE));
  }

  @Test
  @DisplayName("대문자 UUID도 같은 사용자로 추출한다")
  void normalizesUppercaseUuid() {
    assertThat(MentionParser.extract("[@홍길동](momens://user/" + ALICE.toUpperCase() + ")", "body"))
        .containsExactly(UUID.fromString(ALICE));
  }

  @Test
  @DisplayName("링크 텍스트는 판정에 쓰지 않는다")
  void ignoresLinkText() {
    assertThat(MentionParser.extract("[담당자 \\[PM\\]](momens://user/" + ALICE + ")", "body"))
        .containsExactly(UUID.fromString(ALICE));
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(
      strings = {
        "[@홍길동][r]\n\n[r]: momens://user/" + ALICE,
        "[@홍길동](<momens://user/" + ALICE + ">)",
        "> [@홍길동](momens://user/" + ALICE + ")",
      })
  @DisplayName("참조 링크, 꺾쇠 destination, 인용문 안의 링크도 멘션으로 추출한다")
  void extractsOtherLinkForms(String markdown) {
    assertThat(MentionParser.extract(markdown, "body")).containsExactly(UUID.fromString(ALICE));
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(
      strings = {
        "@홍길동 확인 부탁드려요",
        "[문서](https://momens.works/docs)",
        "`[@홍길동](momens://user/" + ALICE + ")`",
        "```\n[@홍길동](momens://user/" + ALICE + ")\n```",
        "~~~md\n[@홍길동](momens://user/" + ALICE + ")\n~~~",
        "    [@홍길동](momens://user/" + ALICE + ")",
        "\\[@홍길동](momens://user/" + ALICE + ")",
        "![@홍길동](momens://user/" + ALICE + ")",
        "<a href=\"momens://user/" + ALICE + "\">@홍길동</a>",
        "<momens://user/" + ALICE + ">",
        "> <momens://user/" + ALICE + ">",
        "<momens://user/abc>",
        "1. canonical 표기는 `[@표시이름](momens://user/<UUID>)`입니다.\n\n"
            + "```sql\nselect count(*) from tasks where description like '%momens://user/%';\n```",
      })
  @DisplayName("멘션 표기가 아니거나 코드 문맥에 있으면 추출하지 않는다")
  void ignoresNonMentions(String markdown) {
    assertThat(MentionParser.extract(markdown, "body")).isEmpty();
  }

  @Test
  @DisplayName("본문이 null이면 빈 집합을 반환한다")
  void returnsEmptyForNull() {
    assertThat(MentionParser.extract(null, "body")).isEmpty();
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(
      strings = {
        "[@홍길동](momens://user/abc)",
        "[@홍길동](momens://user/)",
        "[@홍길동](momens://user/" + ALICE + "/extra)",
        "[@홍길동](momens://user/" + ALICE + "?x=1)",
      })
  @DisplayName("momens://user/ 뒤가 UUID 형식이 아니면 요청 필드의 검증 오류로 거부한다")
  void rejectsInvalidUuid(String markdown) {
    assertThatThrownBy(() -> MentionParser.extract(markdown, "description"))
        .isInstanceOf(FieldValidationException.class)
        .satisfies(exception -> {
          FieldValidationException validation = (FieldValidationException) exception;
          assertThat(validation.getErrorCode()).isEqualTo(CommonErrorCode.COMMON_VALIDATION_FAILED);
          assertThat(((FieldValidationDetails) validation.getDetails()).fields())
              .extracting(FieldValidationDetails.FieldViolation::field)
              .containsExactly("description");
        });
  }
}
