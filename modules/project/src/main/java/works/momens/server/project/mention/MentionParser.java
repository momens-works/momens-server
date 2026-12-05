package works.momens.server.project.mention;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Heading;
import org.commonmark.node.Image;
import org.commonmark.node.Link;
import org.commonmark.node.ListBlock;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;
import works.momens.server.common.api.FieldValidationException;

/**
 * Markdown 본문에서 멘션된 사용자 식별자를 추출합니다.
 *
 * <p>판정 규칙은 {@code docs/spec/task-mentions.md}, 테스트 벡터는 {@code
 * docs/spec/task-mention-vectors.json}에 있습니다. Markdown 이전에 저장된 평문을 보존하도록 들여쓰기 코드 블록과 HTML 블록은 파싱하지
 * 않아 일반 문단으로 읽습니다. 펜스 코드 블록과 인라인 코드 안의 표기는 링크로 파싱되지 않으므로 따로 제외하지 않습니다.
 */
public final class MentionParser {

  public static final String USER_URI_PREFIX = "momens://user/";

  private static final Pattern UUID_PATTERN =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

  // 자동 링크를 원문 첫 글자로 구분하려고 인라인 노드의 원문 위치를 함께 파싱합니다.
  private static final Parser PARSER =
      Parser.builder()
          // 블록 파서는 이 집합의 순회 순서대로 시도되므로 CommonMark 기본 순서에서 두 유형만 뺀 순서를 유지합니다.
          .enabledBlockTypes(
              new LinkedHashSet<>(
                  List.of(
                      BlockQuote.class,
                      Heading.class,
                      FencedCodeBlock.class,
                      ThematicBreak.class,
                      ListBlock.class)))
          .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
          .build();

  private MentionParser() {}

  /**
   * 본문에 나온 순서대로 중복 없이 사용자 식별자를 반환합니다. 본문이 null이면 빈 집합을 반환합니다.
   *
   * @param field UUID 형식이 잘못됐을 때 검증 오류에 담을 요청 필드 이름
   * @throws FieldValidationException {@value #USER_URI_PREFIX} 뒤가 UUID 형식이 아닌 경우
   */
  public static Set<UUID> extract(String markdown, String field) {
    if (markdown == null) {
      return Set.of();
    }
    Set<UUID> userIds = new LinkedHashSet<>();
    PARSER
        .parse(markdown)
        .accept(
            new AbstractVisitor() {
              @Override
              public void visit(Link link) {
                String destination = link.getDestination();
                if (destination.startsWith(USER_URI_PREFIX) && !isAutolink(markdown, link)) {
                  userIds.add(parseUserId(destination, field));
                }
              }

              // 이미지 설명은 웹 에디터에서 일반 텍스트로 표시되므로 그 안의 링크는 멘션이 아닙니다.
              @Override
              public void visit(Image image) {}
            });
    return userIds;
  }

  /** 자동 링크({@code <momens://user/...>})는 표시 이름이 없어 멘션 표기가 아닙니다. */
  private static boolean isAutolink(String markdown, Link link) {
    return markdown.charAt(link.getSourceSpans().getFirst().getInputIndex()) == '<';
  }

  private static UUID parseUserId(String destination, String field) {
    String value = destination.substring(USER_URI_PREFIX.length());
    if (!UUID_PATTERN.matcher(value).matches()) {
      throw FieldValidationException.forField(field, "invalid mention user id");
    }
    return UUID.fromString(value);
  }
}
