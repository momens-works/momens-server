package works.momens.server.workspace.core.internal;

import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.outbox.OutboxAppender;
import works.momens.server.workspace.core.DeleteWorkspaceCommand;
import works.momens.server.workspace.core.WorkspaceDeleter;
import works.momens.server.workspace.core.WorkspaceWebhookCleaner;
import works.momens.server.workspace.membership.WorkspaceMembershipWriter;

@Slf4j
@Service
@RequiredArgsConstructor
class WorkspaceDeleterImpl implements WorkspaceDeleter {

  private final WorkspaceRepository workspaceRepository;
  private final WorkspaceMembershipWriter workspaceMembershipWriter;
  private final WorkspaceWebhookCleaner workspaceWebhookCleaner;
  private final OutboxAppender outboxAppender;

  @Override
  @Transactional
  public void delete(DeleteWorkspaceCommand command) {
    UUID workspaceId = command.workspaceId();
    workspaceMembershipWriter.lockOwner(workspaceId, command.ownerUserId());
    workspaceWebhookCleaner.deleteAfterCommit(workspaceId);
    workspaceRepository.deleteById(workspaceId);
    outboxAppender.append(
        workspaceId, "workspace", workspaceId.toString(), "workspace.deleted", Map.of());
    log.info("workspace deleted workspaceId={} userId={}", workspaceId, command.ownerUserId());
  }
}
