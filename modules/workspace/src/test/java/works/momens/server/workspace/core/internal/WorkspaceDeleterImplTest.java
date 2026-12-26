package works.momens.server.workspace.core.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.outbox.OutboxAppender;
import works.momens.server.workspace.core.DeleteWorkspaceCommand;
import works.momens.server.workspace.core.WorkspaceWebhookCleaner;
import works.momens.server.workspace.membership.WorkspaceMembershipWriter;

@ExtendWith(MockitoExtension.class)
class WorkspaceDeleterImplTest {

  private static final UUID WORKSPACE_ID = UUID.randomUUID();
  private static final UUID OWNER_ID = UUID.randomUUID();

  @Mock private WorkspaceRepository workspaceRepository;
  @Mock private WorkspaceMembershipWriter workspaceMembershipWriter;
  @Mock private WorkspaceWebhookCleaner workspaceWebhookCleaner;
  @Mock private OutboxAppender outboxAppender;
  @InjectMocks private WorkspaceDeleterImpl workspaceDeleter;

  @Test
  @DisplayName("owner를 확인하고 webhook 정리를 예약한 뒤 워크스페이스를 삭제한다")
  void schedulesWebhookCleanupBeforeDeleting() {
    workspaceDeleter.delete(new DeleteWorkspaceCommand(WORKSPACE_ID, OWNER_ID));

    InOrder inOrder =
        inOrder(workspaceMembershipWriter, workspaceWebhookCleaner, workspaceRepository);
    inOrder.verify(workspaceMembershipWriter).lockOwner(WORKSPACE_ID, OWNER_ID);
    inOrder.verify(workspaceWebhookCleaner).deleteAfterCommit(WORKSPACE_ID);
    inOrder.verify(workspaceRepository).deleteById(WORKSPACE_ID);
  }

  @Test
  @DisplayName("owner가 아니면 webhook 정리를 예약하지 않고 아무것도 삭제하지 않는다")
  void doesNothingWhenCallerIsNotOwner() {
    doThrow(new BusinessException(CommonErrorCode.AUTH_FORBIDDEN, Map.of()))
        .when(workspaceMembershipWriter)
        .lockOwner(WORKSPACE_ID, OWNER_ID);

    assertThatThrownBy(
            () -> workspaceDeleter.delete(new DeleteWorkspaceCommand(WORKSPACE_ID, OWNER_ID)))
        .isInstanceOf(BusinessException.class);

    verifyNoInteractions(workspaceWebhookCleaner, workspaceRepository, outboxAppender);
  }
}
