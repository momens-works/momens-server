package works.momens.server.web.minsu;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import works.momens.server.minsu.MinsuQuery;
import works.momens.server.web.WorkspaceAccessChecker;
import works.momens.server.web.minsu.dto.request.MinsuQueryRequest;
import works.momens.server.workspace.membership.WorkspaceRole;

@Service
@RequiredArgsConstructor
class MinsuQueryService {
  private final WorkspaceAccessChecker access;
  private final MinsuQuery minsu;

  MinsuQuery.Response search(UUID workspaceId, UUID userId, MinsuQueryRequest request) {
    access.requireWorkspaceExists(workspaceId);
    access.requireRoleAtLeast(workspaceId, userId, WorkspaceRole.MEMBER);
    var response =
        minsu.search(
            workspaceId,
            userId,
            request.query().strip(),
            request.topK() == null ? 10 : request.topK());
    // 검색과 답변을 기다리는 동안 멤버십이 만료됐을 수 있습니다.
    access.requireRoleAtLeast(workspaceId, userId, WorkspaceRole.MEMBER);
    return response;
  }
}
