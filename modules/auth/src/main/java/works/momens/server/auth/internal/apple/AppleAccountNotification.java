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
   * Apple 공식 문서와 공개 라이브러리에서 사용하는 알림 형식에 차이가 있어 호환성을 보장합니다. {@code events}의 JSON 객체 및 문자열 형식, {@code
   * event_time}의 초 및 밀리초 단위, 계정 삭제 유형의 {@code account-deleted} 및 {@code account-delete} 표기를 모두
   * 지원합니다.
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
      case "consent-revoked", "account-deleted", "account-delete" -> true;
      case "email-enabled", "email-disabled" -> false;
      default -> {
        log.warn("apple account notification ignored: unknown type={}", type);
        yield false;
      }
    };
  }
}
