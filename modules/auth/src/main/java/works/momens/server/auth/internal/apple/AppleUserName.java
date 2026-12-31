package works.momens.server.auth.internal.apple;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;

/**
 * Apple은 사용자가 처음 인증할 때만 이름을 전달하며, 해당 정보는 서명되지 않습니다. 이름이 누락되었거나 유효하지 않은 경우에는 사용하지 않으며, 신규 계정의 이름은
 * 이메일로 대신합니다.
 */
public record AppleUserName(String value) {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Pattern HANGUL = Pattern.compile("[\\p{IsHangul}\\s]+");
  private static final int MAX_LENGTH = 255;

  public static AppleUserName from(String userJson) {
    JsonNode name = parse(userJson).path("name");
    String firstName = text(name.path("firstName"));
    String lastName = text(name.path("lastName"));
    String fullName =
        HANGUL.matcher(lastName + firstName).matches()
            ? lastName + firstName
            : (firstName + " " + lastName).strip();
    return new AppleUserName(fullName.length() <= MAX_LENGTH ? fullName : "");
  }

  private static JsonNode parse(String userJson) {
    if (!StringUtils.hasText(userJson)) {
      return MissingNode.getInstance();
    }
    try {
      return JSON.readTree(userJson);
    } catch (JsonProcessingException e) {
      return MissingNode.getInstance();
    }
  }

  private static String text(JsonNode node) {
    return node.isTextual() ? node.textValue().strip() : "";
  }
}
