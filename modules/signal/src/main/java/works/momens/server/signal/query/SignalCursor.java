package works.momens.server.signal.query;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import works.momens.server.common.api.FieldValidationException;

/**
 * 마지막으로 본 항목의 생성 시각과 id를 감싼 커서. 정렬(생성 시각 내림차순, id 내림차순)에서 커서 위치보다 뒤에 오는 행만 다음 페이지에 담는다.
 *
 * <p>id 비교는 canonical hex 문자열로 한다. PostgreSQL의 uuid 정렬은 바이트(부호 없음) 순서라 Java {@link
 * UUID#compareTo(UUID)}의 부호 있는 비교와 다르고, hex 문자열 사전순이 바이트 순서와 일치한다.
 */
record SignalCursor(Instant createdAt, UUID id) {

  static SignalCursor decode(String cursor) {
    if (cursor == null) {
      return null;
    }
    try {
      String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
      String[] parts = raw.split("\\|");
      if (parts.length != 2) {
        throw new IllegalArgumentException("커서 구성 요소가 2개가 아니다");
      }
      return new SignalCursor(Instant.parse(parts[0]), UUID.fromString(parts[1]));
    } catch (RuntimeException e) {
      throw FieldValidationException.forField("cursor");
    }
  }

  static String encode(Signal signal) {
    String raw = signal.getCreatedAt() + "|" + signal.getId();
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  /** 내림차순 정렬에서 이 커서 위치보다 signal이 뒤(다음 페이지 쪽)에 오면 true. */
  boolean isBefore(Signal signal) {
    int byCreatedAt = signal.getCreatedAt().compareTo(createdAt);
    if (byCreatedAt != 0) {
      return byCreatedAt < 0;
    }
    return signal.getId().toString().compareTo(id.toString()) < 0;
  }
}
