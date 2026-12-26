package works.momens.server.mobile.board;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.minsu.DraftStatus;
import works.momens.server.minsu.TaskDraftStatusReader;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.task.BoardTask;
import works.momens.server.project.task.CreateTaskCommand;
import works.momens.server.project.task.TaskDetail;
import works.momens.server.project.task.TaskErrorCode;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskScope;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.TaskWriter;
import works.momens.server.project.task.UpdateTaskCommand;
import works.momens.server.user.AvatarPreference;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

/**
 * 태스크 보드 조회와 생성, 상세 조회 조합 규칙 검증. 도메인 모듈 public API는 mock으로 두고, 조합 규칙(권한 검사 순서, 그룹 구성, priority 매핑,
 * material_count 채우기, 생성 command 전달, 상세의 assignee 결합과 purpose 개명)만 확인합니다.
 */
@ExtendWith(MockitoExtension.class)
class ProjectTaskServiceTest {

  @Mock private ProjectReader projectReader;
  @Mock private WorkspaceMembershipReader workspaceMembershipReader;
  @Mock private TaskReader taskReader;
  @Mock private TaskWriter taskWriter;
  @Mock private UserService userService;
  @Mock private TaskMaterialAssembler taskMaterialAssembler;
  @Mock private TaskDraftStatusReader taskDraftStatusReader;
  @InjectMocks private ProjectTaskService projectTaskService;

  private static final UUID PROJECT_ID = UUID.randomUUID();
  private static final UUID WORKSPACE_ID = UUID.randomUUID();
  private static final UUID CALLER_ID = UUID.randomUUID();
  private static final Instant CREATED_AT = Instant.parse("2026-07-01T00:00:00Z");
  private static final UUID TASK_ID = UUID.randomUUID();
  private static final LocalDate DUE_DATE = LocalDate.of(2026, 9, 25);

  @Test
  @DisplayName("프로젝트가 없으면 보드 조회는 PROJECT_NOT_FOUND를 던진다")
  void getBoardThrowsProjectNotFoundWhenProjectMissing() {
    when(projectReader.workspaceIdOf(PROJECT_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () -> projectTaskService.getBoard(PROJECT_ID, CALLER_ID, MobileTaskFilter.none()))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ProjectErrorCode.PROJECT_NOT_FOUND);
  }

  @Test
  @DisplayName("호출자가 워크스페이스 멤버가 아니면 보드 조회는 AUTH_FORBIDDEN을 던진다")
  void getBoardThrowsForbiddenWhenCallerIsNotMember() {
    when(projectReader.workspaceIdOf(PROJECT_ID)).thenReturn(Optional.of(WORKSPACE_ID));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () -> projectTaskService.getBoard(PROJECT_ID, CALLER_ID, MobileTaskFilter.none()))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_FORBIDDEN);
  }

  @Test
  @DisplayName("보드는 task를 다섯 상태 그룹에 순서대로 나누고 빈 그룹도 유지한다")
  void getBoardBucketsTasksIntoFiveGroupsInOrderAndKeepsEmptyGroups() {
    stubMember();
    UUID backlogId = UUID.randomUUID();
    UUID todoId = UUID.randomUUID();
    UUID inProgressId = UUID.randomUUID();
    UUID cancelledId = UUID.randomUUID();
    when(taskReader.listTasksByStatus(eq(PROJECT_ID), any()))
        .thenReturn(
            List.of(
                new BoardTask(
                    backlogId,
                    "백로그 태스크",
                    "backlog",
                    "medium",
                    List.of("pm"),
                    null,
                    null,
                    CREATED_AT),
                new BoardTask(
                    todoId, "투두 태스크", "todo", "low", List.of("frontend"), null, null, CREATED_AT),
                new BoardTask(
                    inProgressId,
                    "진행중 태스크",
                    "in_progress",
                    "medium",
                    List.of("pm"),
                    null,
                    null,
                    CREATED_AT),
                new BoardTask(
                    cancelledId,
                    "취소 태스크",
                    "cancelled",
                    "high",
                    List.of("pm"),
                    null,
                    null,
                    CREATED_AT)));

    List<MobileTaskGroup> groups =
        projectTaskService.getBoard(PROJECT_ID, CALLER_ID, MobileTaskFilter.none());

    assertThat(groups)
        .extracting(MobileTaskGroup::status)
        .containsExactly(
            MobileTaskStatus.IN_PROGRESS,
            MobileTaskStatus.TODO,
            MobileTaskStatus.DONE,
            MobileTaskStatus.CANCELLED,
            MobileTaskStatus.BACKLOG);
    assertThat(groups.get(0).tasks()).extracting(MobileTaskCard::id).containsExactly(inProgressId);
    assertThat(groups.get(1).tasks()).extracting(MobileTaskCard::id).containsExactly(todoId);
    assertThat(groups.get(2).tasks()).isEmpty();
    assertThat(groups.get(3).tasks()).extracting(MobileTaskCard::id).containsExactly(cancelledId);
    assertThat(groups.get(4).tasks()).extracting(MobileTaskCard::id).containsExactly(backlogId);
  }

  @Test
  @DisplayName("보드는 담당자 프로필을 한 번에 조회해 카드의 assignee를 채운다")
  void getBoardFillsAssigneeFromProfilesInOneBatch() {
    stubMember();
    UUID assigned = UUID.randomUUID();
    UUID sameAssignee = UUID.randomUUID();
    UUID unassigned = UUID.randomUUID();
    UUID assigneeId = UUID.randomUUID();
    when(taskReader.listTasksByStatus(eq(PROJECT_ID), any()))
        .thenReturn(
            List.of(
                new BoardTask(
                    assigned,
                    "담당자 있는 태스크",
                    "todo",
                    "medium",
                    List.of("pm"),
                    assigneeId,
                    DUE_DATE,
                    CREATED_AT),
                new BoardTask(
                    sameAssignee,
                    "담당자가 같은 태스크",
                    "todo",
                    "medium",
                    List.of("pm"),
                    assigneeId,
                    null,
                    CREATED_AT),
                new BoardTask(
                    unassigned,
                    "담당자 없는 태스크",
                    "todo",
                    "medium",
                    List.of("pm"),
                    null,
                    null,
                    CREATED_AT)));
    when(userService.getProfiles(List.of(assigneeId)))
        .thenReturn(
            List.of(
                new UserProfile(
                    assigneeId,
                    "board-assignee@momens.works",
                    "홍길동",
                    null,
                    null,
                    AvatarPreference.PHOTO,
                    CREATED_AT,
                    CREATED_AT,
                    false)));

    List<MobileTaskCard> cards =
        cardsOf(
            projectTaskService.getBoard(PROJECT_ID, CALLER_ID, MobileTaskFilter.none()),
            MobileTaskStatus.TODO);

    assertThat(cards)
        .extracting(MobileTaskCard::assignee, MobileTaskCard::dueDate)
        .containsExactly(
            tuple(new MobileTaskCard.Assignee(assigneeId, "홍길동", false), DUE_DATE),
            tuple(new MobileTaskCard.Assignee(assigneeId, "홍길동", false), null),
            tuple(null, null));
  }

  @Test
  @DisplayName("보드는 저장된 urgent priority를 그대로 반환한다")
  void getBoardReturnsStoredUrgent() {
    stubMember();
    UUID taskId = UUID.randomUUID();
    when(taskReader.listTasksByStatus(eq(PROJECT_ID), any()))
        .thenReturn(
            List.of(
                new BoardTask(
                    taskId, "긴급 태스크", "todo", "urgent", List.of("pm"), null, null, CREATED_AT)));

    MobileTaskCard card =
        cardsOf(
                projectTaskService.getBoard(PROJECT_ID, CALLER_ID, MobileTaskFilter.none()),
                MobileTaskStatus.TODO)
            .get(0);

    assertThat(card.priority()).isEqualTo("urgent");
    assertThat(card.roles()).containsExactly("pm");
  }

  @Test
  @DisplayName("보드는 자료 개수를 한 번에 조회해 채우고 자료가 없으면 0으로 둔다")
  void getBoardFillsMaterialCountFromLinksInOneBatch() {
    stubMember();
    UUID linked = UUID.randomUUID();
    UUID unlinked = UUID.randomUUID();
    when(taskReader.listTasksByStatus(eq(PROJECT_ID), any()))
        .thenReturn(
            List.of(
                new BoardTask(
                    linked, "자료 있는 태스크", "todo", "medium", List.of("pm"), null, null, CREATED_AT),
                new BoardTask(
                    unlinked,
                    "자료 없는 태스크",
                    "todo",
                    "medium",
                    List.of("pm"),
                    null,
                    null,
                    CREATED_AT)));
    when(taskMaterialAssembler.countMaterials(WORKSPACE_ID, List.of(linked, unlinked)))
        .thenReturn(Map.of(linked, 2));

    List<MobileTaskCard> cards =
        cardsOf(
            projectTaskService.getBoard(PROJECT_ID, CALLER_ID, MobileTaskFilter.none()),
            MobileTaskStatus.TODO);

    assertThat(cards)
        .extracting(MobileTaskCard::id, MobileTaskCard::materialCount)
        .containsExactly(tuple(linked, 2), tuple(unlinked, 0));
    verify(taskMaterialAssembler).countMaterials(WORKSPACE_ID, List.of(linked, unlinked));
  }

  @Test
  @DisplayName("태스크 생성은 요청 값과 워크스페이스, 호출자를 todo 상태 command로 전달한다")
  void createTaskPassesCommandThroughToCreator() {
    stubMember();
    TaskSnapshot created = snapshot(UUID.randomUUID(), "제목", "pm", "high", "todo");
    when(taskWriter.create(any())).thenReturn(created);

    TaskSnapshot result =
        projectTaskService.createTask(
            PROJECT_ID, CALLER_ID, "제목", Set.of(TaskRole.PM), TaskPriority.HIGH, DUE_DATE);

    ArgumentCaptor<CreateTaskCommand> captor = ArgumentCaptor.forClass(CreateTaskCommand.class);
    verify(taskWriter).create(captor.capture());
    CreateTaskCommand command = captor.getValue();
    assertThat(command.projectId()).isEqualTo(PROJECT_ID);
    assertThat(command.workspaceId()).isEqualTo(WORKSPACE_ID);
    assertThat(command.title()).isEqualTo("제목");
    assertThat(command.status()).isEqualTo(TaskStatus.TODO);
    assertThat(command.roles()).containsExactly(TaskRole.PM);
    assertThat(command.priority()).isEqualTo(TaskPriority.HIGH);
    assertThat(command.dueDate()).isEqualTo(DUE_DATE);
    assertThat(command.creatorId()).isEqualTo(CALLER_ID);
    assertThat(result).isSameAs(created);
  }

  @Test
  @DisplayName("호출자가 워크스페이스 멤버가 아니면 태스크 생성은 AUTH_FORBIDDEN을 던진다")
  void createTaskThrowsForbiddenWhenCallerIsNotMember() {
    when(projectReader.workspaceIdOf(PROJECT_ID)).thenReturn(Optional.of(WORKSPACE_ID));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () -> projectTaskService.createTask(PROJECT_ID, CALLER_ID, "제목", null, null, null))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_FORBIDDEN);
  }

  @Test
  @DisplayName("task가 없으면 상세 조회는 TASK_NOT_FOUND를 던진다")
  void getTaskDetailThrowsTaskNotFoundWhenTaskMissing() {
    when(taskReader.findScope(TASK_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> projectTaskService.getTaskDetail(TASK_ID, CALLER_ID))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(TaskErrorCode.TASK_NOT_FOUND);
  }

  @Test
  @DisplayName("삭제된 task의 워크스페이스 멤버가 아니면 복원은 AUTH_FORBIDDEN을 던지고 복원하지 않는다")
  void restoreTaskThrowsForbiddenForNonMemberOfDeletedTaskWorkspace() {
    when(taskReader.findScopeIncludingDeleted(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> projectTaskService.restoreTask(TASK_ID, CALLER_ID))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_FORBIDDEN);
    verify(taskWriter, never()).restoreAsCreator(any(), any());
  }

  @Test
  @DisplayName("task 워크스페이스 멤버가 아니면 상세 조회는 AUTH_FORBIDDEN을 던지고 원장을 조회하지 않는다")
  void getTaskDetailThrowsForbiddenForNonMemberOfTaskWorkspace() {
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> projectTaskService.getTaskDetail(TASK_ID, CALLER_ID))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_FORBIDDEN);
    // 원장 조회는 deadline으로 닫는 경로에서 counter를 올린다. 권한 없는
    // 호출자가 경보 대상 지표를 건드리지 못하도록 권한 확인이 앞선다.
    verify(taskDraftStatusReader, never()).statusOf(any());
  }

  @Test
  @DisplayName("상세 조회는 task보다 draft 원장을 먼저 읽고 draft_status를 반환한다")
  void getTaskDetailReadsLedgerBeforeTask() {
    when(taskDraftStatusReader.statusOf(TASK_ID)).thenReturn(DraftStatus.GENERATING);
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(taskReader.findDetail(TASK_ID)).thenReturn(Optional.of(detail(null, null, List.of())));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));

    MobileTaskDetailView view = projectTaskService.getTaskDetail(TASK_ID, CALLER_ID);

    assertThat(view.draftStatus()).isEqualTo(DraftStatus.GENERATING);
    // 순서가 계약이다. 역순이면 이전 title과 ready가 함께 나가는 창이 열리고, 그때 앱은
    // 재조회를 멈춰 갱신을 영구히 놓친다.
    InOrder order = inOrder(taskDraftStatusReader, taskReader);
    order.verify(taskDraftStatusReader).statusOf(TASK_ID);
    order.verify(taskReader).findDetail(TASK_ID);
  }

  @Test
  @DisplayName("원장 행이 없는 task의 상세는 draft_status를 READY로 반환한다")
  void getTaskDetailReturnsReadyWhenTaskHasNoLedgerRow() {
    // 비동기 도입 이전·비활성·Signal을 거치지 않은 task가 여기 해당한다.
    when(taskDraftStatusReader.statusOf(TASK_ID)).thenReturn(DraftStatus.READY);
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(taskReader.findDetail(TASK_ID)).thenReturn(Optional.of(detail(null, null, List.of())));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));

    assertThat(projectTaskService.getTaskDetail(TASK_ID, CALLER_ID).draftStatus())
        .isEqualTo(DraftStatus.READY);
  }

  @Test
  @DisplayName("상세 조회는 담당자 프로필을 결합하고 저장된 urgent priority를 반환한다")
  void getTaskDetailJoinsAssigneeProfileAndReturnsStoredUrgent() {
    UUID assigneeId = UUID.randomUUID();
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(taskReader.findDetail(TASK_ID))
        .thenReturn(
            Optional.of(
                detail(
                    assigneeId,
                    "화면 흐름 정리",
                    List.of(new TaskDetail.ChecklistItem(UUID.randomUUID(), "완료기준", true)))));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
    when(userService.getProfile(assigneeId)).thenReturn(profile(assigneeId, "홍길동"));

    MobileTaskDetail result = projectTaskService.getTaskDetail(TASK_ID, CALLER_ID).detail();

    assertThat(result.assignee())
        .isEqualTo(
            new MobileTaskDetail.Assignee(
                assigneeId, "홍길동", "https://lh3.googleusercontent.com/a/gildong", false));
    assertThat(result.priority()).isEqualTo("urgent");
    assertThat(result.dueDate()).isEqualTo(DUE_DATE);
    assertThat(result.purpose()).isEqualTo("화면 흐름 정리");
    assertThat(result.checklistItems())
        .extracting(TaskDetail.ChecklistItem::title)
        .containsExactly("완료기준");
    assertThat(result.canDelete()).isTrue();
  }

  @Test
  @DisplayName("이니셜을 고른 담당자는 저장된 사진이 있어도 상세에 사진 없이 반환한다")
  void getTaskDetailOmitsAvatarOfAssigneePreferringInitials() {
    UUID assigneeId = UUID.randomUUID();
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(taskReader.findDetail(TASK_ID))
        .thenReturn(Optional.of(detail(assigneeId, null, List.of())));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
    when(userService.getProfile(assigneeId))
        .thenReturn(
            new UserProfile(
                assigneeId,
                "gildong@momens.works",
                "홍길동",
                null,
                "https://lh3.googleusercontent.com/a/gildong",
                AvatarPreference.INITIALS,
                null,
                null,
                false));

    MobileTaskDetail result = projectTaskService.getTaskDetail(TASK_ID, CALLER_ID).detail();

    assertThat(result.assignee())
        .isEqualTo(new MobileTaskDetail.Assignee(assigneeId, "홍길동", null, false));
  }

  @Test
  @DisplayName("담당자가 탈퇴했으면 상세에 탈퇴한 사용자로 표시한다")
  void getTaskDetailMarksDeletedAssignee() {
    UUID assigneeId = UUID.randomUUID();
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(taskReader.findDetail(TASK_ID))
        .thenReturn(Optional.of(detail(assigneeId, null, List.of())));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
    when(userService.getProfile(assigneeId)).thenReturn(deletedProfile(assigneeId));

    MobileTaskDetail result = projectTaskService.getTaskDetail(TASK_ID, CALLER_ID).detail();

    assertThat(result.assignee())
        .isEqualTo(new MobileTaskDetail.Assignee(assigneeId, "탈퇴한 사용자", null, true));
  }

  @Test
  @DisplayName("담당자가 탈퇴했으면 보드 카드에 탈퇴한 사용자로 표시한다")
  void getBoardMarksDeletedAssignee() {
    stubMember();
    UUID assigneeId = UUID.randomUUID();
    when(taskReader.listTasksByStatus(eq(PROJECT_ID), any()))
        .thenReturn(
            List.of(
                new BoardTask(
                    UUID.randomUUID(),
                    "태스크",
                    "todo",
                    "medium",
                    List.of("pm"),
                    assigneeId,
                    null,
                    CREATED_AT)));
    when(userService.getProfiles(List.of(assigneeId)))
        .thenReturn(List.of(deletedProfile(assigneeId)));

    List<MobileTaskCard> cards =
        cardsOf(
            projectTaskService.getBoard(PROJECT_ID, CALLER_ID, MobileTaskFilter.none()),
            MobileTaskStatus.TODO);

    assertThat(cards)
        .extracting(MobileTaskCard::assignee)
        .containsExactly(new MobileTaskCard.Assignee(assigneeId, "탈퇴한 사용자", true));
  }

  @Test
  @DisplayName("담당자와 purpose가 없으면 상세는 null과 빈 목록을 반환한다")
  void getTaskDetailReturnsNullAssigneeAndPurposeWhenUnset() {
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(taskReader.findDetail(TASK_ID)).thenReturn(Optional.of(detail(null, null, List.of())));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));

    MobileTaskDetail result = projectTaskService.getTaskDetail(TASK_ID, CALLER_ID).detail();

    assertThat(result.assignee()).isNull();
    assertThat(result.purpose()).isNull();
    assertThat(result.checklistItems()).isEmpty();
    assertThat(result.materials()).isEmpty();
    assertThat(result.openQuestions()).isEmpty();
    assertThat(result.nextAction()).isNull();
  }

  @Test
  @DisplayName("상세 조회는 민수 산출물 필드를 변환 없이 그대로 반환한다")
  void getTaskDetailPassesMinsuFieldsThroughUnchanged() {
    UUID questionId = UUID.randomUUID();
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(taskReader.findDetail(TASK_ID))
        .thenReturn(
            Optional.of(
                detail(
                    null,
                    null,
                    List.of(),
                    List.of(new TaskDetail.OpenQuestion(questionId, "권한 거부 시 대체 흐름을 둘지 검토 필요")),
                    "권한 거부 흐름을 PM과 확정하세요.")));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));

    MobileTaskDetail result = projectTaskService.getTaskDetail(TASK_ID, CALLER_ID).detail();

    // 민수 산출물은 모바일 응답 표기 변환 없이 그대로 반환합니다.
    assertThat(result.openQuestions())
        .containsExactly(new TaskDetail.OpenQuestion(questionId, "권한 거부 시 대체 흐름을 둘지 검토 필요"));
    assertThat(result.nextAction()).isEqualTo("권한 거부 흐름을 PM과 확정하세요.");
  }

  @Test
  @DisplayName("상세 조회는 TaskMaterialAssembler가 조립한 자료를 materials로 반환한다")
  void getTaskDetailUsesAssembledMaterials() {
    MobileTaskDetail.Material material =
        new MobileTaskDetail.Material(
            UUID.randomUUID(),
            "권한 요청 화면 v2",
            "설명 문구 변경",
            "figma",
            Instant.parse("2026-06-28T00:48:00Z"),
            "https://figma.example/p");
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(taskReader.findDetail(TASK_ID)).thenReturn(Optional.of(detail(null, null, List.of())));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
    when(taskMaterialAssembler.getMaterials(WORKSPACE_ID, TASK_ID)).thenReturn(List.of(material));

    List<MobileTaskDetail.Material> materials =
        projectTaskService.getTaskDetail(TASK_ID, CALLER_ID).detail().materials();

    assertThat(materials).containsExactly(material);
    verify(taskMaterialAssembler).getMaterials(WORKSPACE_ID, TASK_ID);
  }

  @Test
  @DisplayName("task가 없으면 수정은 TASK_NOT_FOUND를 던진다")
  void updateTaskThrowsTaskNotFoundWhenTaskMissing() {
    when(taskReader.findScope(TASK_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() ->
            projectTaskService.updateTask(
                TASK_ID,
                CALLER_ID,
                "제목",
                Set.of(TaskRole.PM),
                null,
                TaskPriority.MEDIUM,
                null,
                true,
                TaskStatus.TODO,
                null,
                List.of(),
                null))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(TaskErrorCode.TASK_NOT_FOUND);
  }

  @Test
  @DisplayName("호출자가 워크스페이스 멤버가 아니면 수정은 AUTH_FORBIDDEN을 던진다")
  void updateTaskThrowsForbiddenWhenCallerIsNotMember() {
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() ->
            projectTaskService.updateTask(
                TASK_ID,
                CALLER_ID,
                "제목",
                Set.of(TaskRole.PM),
                null,
                TaskPriority.MEDIUM,
                null,
                true,
                TaskStatus.TODO,
                null,
                List.of(),
                null))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_FORBIDDEN);
  }

  @Test
  @DisplayName("수정은 편집 가능한 전체 상태를 command로 전달한다")
  void updateTaskSendsFullEditableStateToEditor() {
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
    List<ChecklistEdit> items = List.of(new ChecklistEdit(null, "A", true));

    projectTaskService.updateTask(
        TASK_ID,
        CALLER_ID,
        "제목",
        Set.of(TaskRole.BACKEND),
        null,
        TaskPriority.HIGH,
        DUE_DATE,
        true,
        TaskStatus.IN_PROGRESS,
        "수정한 목적",
        items,
        null);

    ArgumentCaptor<UpdateTaskCommand> captor = ArgumentCaptor.forClass(UpdateTaskCommand.class);
    verify(taskWriter).update(captor.capture());
    UpdateTaskCommand command = captor.getValue();
    assertThat(command.taskId()).isEqualTo(TASK_ID);
    assertThat(command.title()).isEqualTo("제목");
    assertThat(command.roles()).containsExactly(TaskRole.BACKEND);
    assertThat(command.assigneeId()).isNull();
    assertThat(command.priority()).isEqualTo(TaskPriority.HIGH);
    assertThat(command.dueDate()).isEqualTo(DUE_DATE);
    assertThat(command.status()).isEqualTo(TaskStatus.IN_PROGRESS);
    assertThat(command.purpose()).isEqualTo("수정한 목적");
    assertThat(command.checklistItems())
        .containsExactly(new UpdateTaskCommand.ChecklistItemEdit(null, "A", true));
  }

  @Test
  @DisplayName("task가 없으면 체크리스트 토글은 TASK_NOT_FOUND를 던진다")
  void toggleChecklistItemThrowsTaskNotFoundWhenTaskMissing() {
    when(taskReader.findScope(TASK_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() ->
            projectTaskService.toggleChecklistItem(
                TASK_ID, CALLER_ID, UUID.randomUUID(), true, null))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(TaskErrorCode.TASK_NOT_FOUND);
  }

  @Test
  @DisplayName("체크리스트 토글은 writer에 위임하고 갱신된 체크리스트를 반환한다")
  void toggleChecklistItemPassesThroughToEditor() {
    UUID itemId = UUID.randomUUID();
    when(taskReader.findScope(TASK_ID))
        .thenReturn(Optional.of(new TaskScope(WORKSPACE_ID, PROJECT_ID)));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
    when(taskWriter.toggleChecklistItem(TASK_ID, itemId, true, null))
        .thenReturn(
            detail(null, null, List.of(new TaskDetail.ChecklistItem(itemId, "완료기준", true))));

    MobileTaskDetail result =
        projectTaskService.toggleChecklistItem(TASK_ID, CALLER_ID, itemId, true, null);

    assertThat(result.checklistItems())
        .extracting(TaskDetail.ChecklistItem::completed)
        .containsExactly(true);
  }

  private static TaskDetail detail(
      UUID assigneeId, String description, List<TaskDetail.ChecklistItem> checklistItems) {
    return detail(assigneeId, description, checklistItems, List.of(), null);
  }

  private static TaskDetail detail(
      UUID assigneeId,
      String description,
      List<TaskDetail.ChecklistItem> checklistItems,
      List<TaskDetail.OpenQuestion> openQuestions,
      String nextAction) {
    return new TaskDetail(
        TASK_ID,
        PROJECT_ID,
        WORKSPACE_ID,
        "1차 와이어프레임",
        "todo",
        "urgent",
        List.of("pm"),
        assigneeId,
        CALLER_ID,
        DUE_DATE,
        description,
        checklistItems,
        openQuestions,
        nextAction,
        0L);
  }

  private static TaskSnapshot snapshot(
      UUID id, String title, String role, String priority, String status) {
    return new TaskSnapshot(
        id,
        WORKSPACE_ID,
        PROJECT_ID,
        null,
        "MOM-0001",
        title,
        null,
        status,
        priority,
        List.of(),
        null,
        List.of(),
        null,
        null,
        CREATED_AT,
        CREATED_AT,
        0L,
        "manual",
        null);
  }

  private static List<MobileTaskCard> cardsOf(
      List<MobileTaskGroup> groups, MobileTaskStatus status) {
    return groups.stream()
        .filter(group -> group.status() == status)
        .findFirst()
        .orElseThrow()
        .tasks();
  }

  private static UserProfile deletedProfile(UUID id) {
    return new UserProfile(
        id, null, null, null, null, AvatarPreference.PHOTO, CREATED_AT, CREATED_AT, true);
  }

  private static UserProfile profile(UUID id, String name) {
    return new UserProfile(
        id,
        "gildong@momens.works",
        name,
        "backend",
        "https://lh3.googleusercontent.com/a/gildong",
        AvatarPreference.PHOTO,
        null,
        null,
        false);
  }

  private void stubMember() {
    when(projectReader.workspaceIdOf(PROJECT_ID)).thenReturn(Optional.of(WORKSPACE_ID));
    when(workspaceMembershipReader.roleOf(WORKSPACE_ID, CALLER_ID))
        .thenReturn(Optional.of(WorkspaceRole.MEMBER));
  }
}
