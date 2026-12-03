package works.momens.server.project.mention;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import works.momens.server.common.api.BusinessException;
import works.momens.server.workspace.membership.MembershipErrorCode;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;

/** 새로 멘션된 사용자가 워크스페이스 멤버인지 확인합니다. */
@Component
@RequiredArgsConstructor
public class MentionedMemberValidator {

  private final WorkspaceMembershipReader workspaceMembershipReader;

  /**
   * 멤버가 아닌 사용자가 있으면 첫 사용자로 {@code WORKSPACE_MEMBER_NOT_FOUND}를 던집니다.
   *
   * <p>이미 관계가 저장된 사용자는 호출자가 제외하고 전달합니다. 멘션된 뒤 워크스페이스를 떠난 사용자의 멘션은 본문에 남아 있어도 다른 수정을 막지 않아야 하기
   * 때문입니다.
   */
  public void requireMembers(UUID workspaceId, Collection<UUID> userIds) {
    for (UUID userId : userIds) {
      if (workspaceMembershipReader.roleOf(workspaceId, userId).isEmpty()) {
        throw new BusinessException(
            MembershipErrorCode.WORKSPACE_MEMBER_NOT_FOUND,
            Map.of("workspace_id", workspaceId.toString(), "user_id", userId.toString()));
      }
    }
  }
}
