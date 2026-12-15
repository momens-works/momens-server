package works.momens.server.mobile.board;

import java.time.LocalDate;
import works.momens.server.common.api.FieldValidationException;

/** 모바일 태스크 보드에서 마감일을 기준으로 태스크를 조회하기 위한 기간을 정의합니다. */
record DueDateRange(LocalDate from, LocalDate to) {

  static final String DUE_DATE_FROM = "due_date_from";
  static final String DUE_DATE_TO = "due_date_to";

  DueDateRange {
    if (from == null && to == null) {
      throw new IllegalArgumentException("조회 기간의 시작일과 종료일 중 하나 이상을 지정해야 합니다.");
    }
    if (from != null && to != null && from.isAfter(to)) {
      throw FieldValidationException.forField(DUE_DATE_FROM);
    }
  }

  boolean contains(LocalDate dueDate) {
    if (dueDate == null) {
      return false;
    }
    return (from == null || !dueDate.isBefore(from)) && (to == null || !dueDate.isAfter(to));
  }
}
