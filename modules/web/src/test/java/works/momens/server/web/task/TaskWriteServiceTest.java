package works.momens.server.web.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import works.momens.server.common.api.BusinessException;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.task.CreateTaskCommand;
import works.momens.server.project.task.PatchTaskCommand;
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskScope;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.TaskWriter;
import works.momens.server.signal.SignalInbox;
import works.momens.server.signal.SignalReader;
import works.momens.server.web.WorkspaceAccessChecker;
import works.momens.server.web.task.dto.request.CreateWebTaskRequest;
import works.momens.server.web.task.dto.request.UpdateWebTaskRequest;
import works.momens.server.workspace.core.WorkspaceReader;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

@ExtendWith(MockitoExtension.class)
class TaskWriteServiceTest {

  private static final UUID WORKSPACE_ID = UUID.randomUUID();
  private static final UUID PROJECT_ID = UUID.randomUUID();
  private static final UUID TASK_ID = UUID.randomUUID();
  private static final UUID USER_ID = UUID.randomUUID();

  @Mock private TaskWriter taskWriter;
  @Mock private TaskReader taskReader;
  @Mock private ProjectReader projectReader;
  @Mock private WorkspaceReader workspaceReader;
  @Mock private WorkspaceMembershipReader workspaceMembershipReader;
  @Mock private SignalReader signalReader;
  @Mock private SignalInbox inbox;
  private TaskWriteService service;

  @BeforeEach
  void setUp() {
    service =
        new TaskWriteService(
            taskWriter,
            taskReader,
            projectReader,
            new WorkspaceAccessChecker(workspaceReader, workspaceMembershipReader),
            signalReader,
            inbox);
  }

  @Test
  @DisplayName("상태와 우선순위를 생략하면 status는 backlog로, priority는 도메인 기본값에 맡긴다")
  void createUsesBacklogAndLeavesPriorityDefaultToDomainWhenValuesAreOmitted() {
    when(projectReader.workspaceIdOf(PROJECT_ID)).thenReturn(Optional.of(WORKSPACE_ID));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, USER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
    when(taskWriter.create(any(), any(), any(), any(), eq(true))).thenReturn(task());

    service.create(
        PROJECT_ID,
        USER_ID,
        new CreateWebTaskRequest("제목", null, null, null, null, null, null, null, null, null, null));

    ArgumentCaptor<CreateTaskCommand> captor = ArgumentCaptor.captor();
    verify(taskWriter).create(captor.capture(), any(), any(), any(), eq(true));
    assertThat(captor.getValue().status()).isEqualTo(TaskStatus.BACKLOG);
    assertThat(captor.getValue().priority()).isNull();
    assertThat(captor.getValue().creatorId()).isEqualTo(USER_ID);
  }

  @Test
  @DisplayName("빈 제목은 반영하지 않고 status를 null로 지정하면 거부한다")
  void patchKeepsTitleOnEmptyStringAndRejectsNullStatus() {
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, USER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
    when(taskWriter.patch(any(), any(), any(), any(), eq(false))).thenReturn(task());

    UpdateWebTaskRequest request = new UpdateWebTaskRequest();
    request.setTitle("");
    request.setStatus(TaskStatus.IN_PROGRESS);
    service.update(TASK_ID, USER_ID, request);

    ArgumentCaptor<PatchTaskCommand> captor = ArgumentCaptor.captor();
    verify(taskWriter).patch(captor.capture(), any(), any(), any(), eq(false));
    assertThat(captor.getValue().titleSet()).isFalse();
    assertThat(captor.getValue().status()).isEqualTo(TaskStatus.IN_PROGRESS);
    assertThat(captor.getValue().statusSet()).isTrue();
    assertThat(captor.getValue().prioritySet()).isFalse();

    request.setStatus(null);
    assertThatThrownBy(() -> service.update(TASK_ID, USER_ID, request))
        .isInstanceOf(BusinessException.class);
  }

  private static TaskSnapshot task() {
    return new TaskSnapshot(
        TASK_ID,
        WORKSPACE_ID,
        PROJECT_ID,
        null,
        "MOM-100",
        "제목",
        null,
        "backlog",
        "medium",
        List.of(),
        null,
        List.of(),
        null,
        null,
        Instant.EPOCH,
        Instant.EPOCH,
        0L,
        "manual",
        null);
  }
}
