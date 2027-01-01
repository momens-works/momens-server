package works.momens.server.accountdeletion.internal;

import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.accountdeletion.AccountDeletion;
import works.momens.server.auth.AppleTokenRevocation;
import works.momens.server.auth.UserSessionRevoker;
import works.momens.server.mcp.grant.McpGrantWriter;
import works.momens.server.notification.PushUserDataCleaner;
import works.momens.server.project.task.TaskWriter;
import works.momens.server.user.UserDeleter;
import works.momens.server.workspace.core.WorkspaceDeparture;
import works.momens.server.workspace.core.WorkspaceDeparturePlan;

@Slf4j
@Service
@RequiredArgsConstructor
class AccountDeletionImpl implements AccountDeletion {

  private final UserDeleter userDeleter;
  private final WorkspaceDeparture workspaceDeparture;
  private final UserSessionRevoker userSessionRevoker;
  private final AppleTokenRevocation appleTokenRevocation;
  private final McpGrantWriter mcpGrantWriter;
  private final PushUserDataCleaner pushUserDataCleaner;
  private final TaskWriter taskWriter;

  @Override
  @Transactional(readOnly = true)
  public WorkspaceDeparturePlan check(UUID userId) {
    return workspaceDeparture.plan(userId);
  }

  @Override
  @Transactional
  public void delete(UUID userId, Set<UUID> confirmedWorkspaceIds) {
    userDeleter.lock(userId);
    // 초대를 사용자의 이메일로 찾아 폐기하므로 개인정보보다 먼저 정리합니다.
    workspaceDeparture.departAll(userId, confirmedWorkspaceIds);
    userSessionRevoker.revokeAll(userId);
    appleTokenRevocation.request(userId);
    mcpGrantWriter.revokeAllByUserId(userId);
    pushUserDataCleaner.cleanUp(userId);
    taskWriter.recordAssigneeDeleted(userId);
    userDeleter.delete(userId);
    log.info("account deleted userId={}", userId);
  }
}
