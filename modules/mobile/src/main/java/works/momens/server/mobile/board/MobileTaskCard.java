package works.momens.server.mobile.board;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** 모바일 보드의 태스크 카드입니다. */
public record MobileTaskCard(
    UUID id,
    String title,
    List<String> roles,
    Assignee assignee,
    String priority,
    LocalDate dueDate,
    int materialCount) {

  /** 카드에 표시할 담당자 정보입니다. 카드에는 사진을 표시하지 않으므로 포함하지 않습니다. */
  public record Assignee(UUID id, String name, boolean deleted) {}
}
