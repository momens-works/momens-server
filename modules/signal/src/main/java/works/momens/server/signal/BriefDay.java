package works.momens.server.signal;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;

/** 브리프의 하루 시간 범위를 정의합니다. 시그널 목록과 요약 문단의 기준일이 일치하도록 공통 시간 범위를 제공합니다(ADR-0026). */
public final class BriefDay {

  public static final String ZONE_ID = "Asia/Seoul";
  public static final int START_HOUR = 6;

  private static final ZoneId ZONE = ZoneId.of(ZONE_ID);
  private static final LocalTime START_TIME = LocalTime.of(START_HOUR, 0);

  private BriefDay() {}

  /** 시그널 created_at을 거를 조회 범위. */
  public record Range(Instant from, Instant toExclusive) {}

  /** 현재 시각이 속한 브리프의 기준일입니다. */
  public static LocalDate today(Clock clock) {
    return dateOf(clock.instant());
  }

  /** 주어진 시각이 속한 브리프의 기준일입니다. */
  public static LocalDate dateOf(Instant instant) {
    LocalDateTime local = LocalDateTime.ofInstant(instant, ZONE);
    return local.toLocalTime().isBefore(START_TIME)
        ? local.toLocalDate().minusDays(1)
        : local.toLocalDate();
  }

  public static Range rangeOf(LocalDate date) {
    Instant from = date.atTime(START_TIME).atZone(ZONE).toInstant();
    Instant toExclusive = date.plusDays(1).atTime(START_TIME).atZone(ZONE).toInstant();
    return new Range(from, toExclusive);
  }
}
