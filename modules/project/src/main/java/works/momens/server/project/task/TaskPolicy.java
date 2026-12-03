package works.momens.server.project.task;

import java.util.UUID;

/**
 * 태스크의 제약 조건과 권한 규칙을 정의합니다. 제목의 최대 길이, 본문 멘션 규칙의 API 설명, 태스크 삭제 및 복구 권한을 관리합니다.
 *
 * <p>MCP 도구 스키마는 JSON 리소스로 관리하므로 상수를 직접 참조할 수 없습니다. 대신 스키마에 정의된 최대 길이가 이 상수와 일치하는지 테스트로 검증합니다.
 */
public final class TaskPolicy {

  public static final int TITLE_MAX_LENGTH = 70;

  /**
   * task 본문과 댓글을 받는 요청 필드의 OpenAPI 설명에 붙이는 멘션 규칙입니다. 표기 계약은 {@code docs/spec/task-mentions.md}에
   * 있습니다.
   */
  public static final String MENTION_DESCRIPTION =
      " `[@표시이름](momens://user/<UUID>)` 링크는 멘션으로 저장하며, 코드 블록과 인라인 코드 안의 표기는 멘션이 아닙니다."
          + " UUID 형식이 잘못되면 400 `COMMON_VALIDATION_FAILED`, 새로 멘션한 사용자가 워크스페이스 멤버가 아니면"
          + " 404 `WORKSPACE_MEMBER_NOT_FOUND`로 요청 전체를 거부합니다.";

  private TaskPolicy() {}

  /**
   * 모바일 태스크 삭제 및 복구 요청에 대한 사용자 권한을 확인합니다. 태스크 작성자만 삭제하거나 복구할 수 있으며, 작성자 정보가 없는 태스크는 누구도 삭제하거나 복구할 수
   * 없습니다. 웹에서는 워크스페이스 멤버라면 누구나 태스크를 삭제할 수 있으므로 이 규칙을 적용하지 않습니다.
   */
  public static boolean canDelete(UUID creatorId, UUID userId) {
    return creatorId != null && creatorId.equals(userId);
  }

  static void requireTitleWithinLimit(String title) {
    if (title != null && title.length() > TITLE_MAX_LENGTH) {
      throw new IllegalArgumentException("title은 " + TITLE_MAX_LENGTH + "자를 초과할 수 없습니다.");
    }
  }
}
