package works.momens.server.project.mention;

import java.util.Collection;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;

/** 새로 멘션된 사용자가 워크스페이스 멤버인지 확인합니다. */
@Component
@RequiredArgsConstructor
public class MentionedMemberValidator {

  private final WorkspaceMembershipReader workspaceMembershipReader;

  /**
   * 멤버가 아닌 사용자가 있으면 {@code COMMON_VALIDATION_FAILED}로 거부합니다.
   *
   * @param field 검증 오류에 담을 요청 필드 이름
   */
  public void requireMembers(UUID workspaceId, Collection<UUID> userIds, String field) {
    for (UUID userId : userIds) {
      if (workspaceMembershipReader.roleOf(workspaceId, userId).isEmpty()) {
        throw FieldValidationException.forField(field);
      }
    }
  }
}
