package works.momens.server.project.mention;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Link;
import org.commonmark.parser.Parser;
import works.momens.server.common.api.FieldValidationException;

/**
 * Markdown 본문에서 멘션된 사용자 식별자를 추출합니다.
 *
 * <p>CommonMark 링크 중 destination이 {@value #USER_URI_PREFIX}로 시작하는 것을 멘션으로 봅니다. 링크 텍스트는 판정에 쓰지 않습니다.
 * 코드 블록과 인라인 코드 안의 표기는 링크로 파싱되지 않으므로 멘션이 아닙니다. 표기 계약은 {@code docs/spec/task-mentions.md}에 있습니다.
 */
public final class MentionParser {

  public static final String USER_URI_PREFIX = "momens://user/";

  private static final Pattern UUID_PATTERN =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

  private static final Parser PARSER = Parser.builder().build();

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
                if (destination.startsWith(USER_URI_PREFIX)) {
                  userIds.add(parseUserId(destination, field));
                }
                visitChildren(link);
              }
            });
    return Collections.unmodifiableSet(userIds);
  }

  private static UUID parseUserId(String destination, String field) {
    String value = destination.substring(USER_URI_PREFIX.length());
    if (!UUID_PATTERN.matcher(value).matches()) {
      throw FieldValidationException.forField(field, "invalid mention user id");
    }
    return UUID.fromString(value);
  }
}
