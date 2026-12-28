package works.momens.server.auth.internal.apple;

import com.nimbusds.jose.util.JSONObjectUtils;
import java.text.ParseException;
import java.time.Instant;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.jwt.Jwt;

@Slf4j
public record AppleAccountNotification(String sub, Instant eventTime, boolean endsSessions) {

  private static final long MIN_EPOCH_MILLIS = 1_000_000_000_000L;

  /**
   * Apple 공식 문서와 공개 라이브러리에서 사용하는 알림 형식에 차이가 있어 {@code events}는 JSON 객체와 문자열 형식을, {@code
   * event_time}은 초와 밀리초 단위를 모두 지원합니다. 알림 내용을 해석할 수 없는 경우에는 세션 종료 여부를 판단할 수 없으므로, Apple에서 알림을 다시
   * 전송하도록 HTTP 500을 반환합니다.
   */
  static AppleAccountNotification from(Jwt jwt) {
    try {
      Map<String, Object> events = readEvents(jwt.getClaims());
      return new AppleAccountNotification(
          requireString(events, "sub"),
          toInstant(JSONObjectUtils.getLong(events, "event_time")),
          endsSessions(requireString(events, "type")));
    } catch (ParseException e) {
      throw new IllegalStateException("Apple account notification is not readable", e);
    }
  }

  private static Map<String, Object> readEvents(Map<String, Object> claims) throws ParseException {
    Map<String, Object> events =
        claims.get("events") instanceof String json
            ? JSONObjectUtils.parse(json)
            : JSONObjectUtils.getJSONObject(claims, "events");
    if (events == null) {
      throw new ParseException("events is missing", 0);
    }
    return events;
  }

  private static String requireString(Map<String, Object> events, String key)
      throws ParseException {
    String value = JSONObjectUtils.getString(events, key);
    if (value == null) {
      throw new ParseException(key + " is missing", 0);
    }
    return value;
  }

  private static Instant toInstant(long eventTime) {
    return eventTime >= MIN_EPOCH_MILLIS
        ? Instant.ofEpochMilli(eventTime)
        : Instant.ofEpochSecond(eventTime);
  }

  private static boolean endsSessions(String type) {
    return switch (type) {
      case "consent-revoked", "account-deleted" -> true;
      case "email-enabled", "email-disabled" -> false;
      default -> {
        log.warn("apple account notification ignored: unknown type={}", type);
        yield false;
      }
    };
  }
}
