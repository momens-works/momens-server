package works.momens.server.mcp.tools.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import works.momens.server.mcp.configuration.McpWebProperties;
import works.momens.server.mcp.grant.McpGrantDetail;
import works.momens.server.mcp.grant.McpGrantReader;
import works.momens.server.mcp.grant.McpScope;
import works.momens.server.mcp.transport.McpAuthenticationContext;
import works.momens.server.mcp.transport.McpToolDefinition;
import works.momens.server.project.core.ProjectDetail;
import works.momens.server.project.core.ProjectDetailReader;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.core.ProjectSnapshot;
import works.momens.server.project.milestone.MilestoneDetail;
import works.momens.server.project.milestone.MilestoneReader;
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.taskupdate.TaskUpdateDetail;
import works.momens.server.project.taskupdate.TaskUpdateReader;
import works.momens.server.user.AvatarPreference;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;
import works.momens.server.workspace.core.WorkspaceDetail;
import works.momens.server.workspace.core.WorkspaceReader;
import works.momens.server.workspace.membership.WorkspaceMembershipDetail;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

class McpReadToolServiceTest {
  private final WorkspaceReader workspaces = mock(WorkspaceReader.class);
  private final McpTaskLinks links =
      new McpTaskLinks(new McpWebProperties(URI.create("https://app.example.com")), workspaces);
  private final ObjectMapper mapper = new ObjectMapper();
  private final McpGrantReader grants = mock(McpGrantReader.class);
  private final WorkspaceMembershipReader memberships = mock(WorkspaceMembershipReader.class);
  private final UserService users = mock(UserService.class);
  private final ProjectDetailReader projects = mock(ProjectDetailReader.class);
  private final ProjectReader projectAccess = mock(ProjectReader.class);
  private final MilestoneReader milestones = mock(MilestoneReader.class);
  private final TaskReader tasks = mock(TaskReader.class);
  private final TaskUpdateReader updates = mock(TaskUpdateReader.class);
  private final UUID workspaceId = UUID.randomUUID();
  private final UUID userId = UUID.randomUUID();
  private final UUID projectId = UUID.randomUUID();
  private final UUID taskId = UUID.randomUUID();
  private final UUID milestoneId = UUID.randomUUID();
  private final Instant now = Instant.parse("2026-09-27T03:04:00Z");
  private final McpAuthenticationContext context =
      new McpAuthenticationContext(
          UUID.randomUUID(),
          userId,
          "client",
          workspaceId,
          Arrays.stream(McpScope.values()).map(McpScope::value).collect(Collectors.toSet()));
  private McpReadToolService service;

  @BeforeEach
  void setup() throws Exception {
    when(workspaces.findById(workspaceId))
        .thenReturn(
            Optional.of(new WorkspaceDetail(workspaceId, "Momens", "momens", null, now, now)));
    service =
        new McpReadToolService(
            mapper,
            grants,
            memberships,
            users,
            projects,
            projectAccess,
            milestones,
            tasks,
            updates,
            links);
    when(grants.findActive(context.grantId()))
        .thenReturn(Optional.of(grant(context.scopes().stream().toList())));
    when(memberships.roleOf(workspaceId, userId)).thenReturn(Optional.of(WorkspaceRole.MEMBER));
  }

  @Test
  @DisplayName("읽기 도구 schema는 golden과 일치하고 외부 수정에 영향받지 않으며 scope로 필터링된다")
  void catalogMatchesGoldenAndDoesNotExposeMutableSchema() throws Exception {
    ArrayNode actual = mapper.createArrayNode();
    for (McpToolDefinition tool : service.list(context)) {
      actual
          .addObject()
          .put("name", tool.name())
          .put("description", tool.description())
          .set("inputSchema", tool.inputSchema());
    }
    try (InputStream input = new ClassPathResource("mcp/read-tools-golden.json").getInputStream()) {
      assertThat(actual).isEqualTo(mapper.readTree(input));
    }
    assertThat(service.list(context)).isEqualTo(service.list(context));
    ((ObjectNode) service.list(context).getFirst().inputSchema()).put("type", "array");
    assertThat(service.list(context).getFirst().inputSchema().path("type").asText())
        .isEqualTo("object");
    McpAuthenticationContext limited =
        new McpAuthenticationContext(
            context.grantId(), userId, "client", workspaceId, Set.of(McpScope.TASKS_READ.value()));
    assertThat(service.list(limited))
        .extracting(McpToolDefinition::name)
        .containsExactly("get_task", "list_tasks", "list_tasks_v2", "list_task_updates");
  }

  @ParameterizedTest
  @DisplayName("철회된 grant는 도메인 조회 전에 모든 읽기 도구 호출을 차단한다")
  @ValueSource(
      strings = {
        "list_projects",
        "list_members",
        "list_milestones",
        "list_tasks",
        "list_tasks_v2",
        "get_task",
        "list_task_updates"
      })
  void revokedGrantBlocksEveryToolBeforeDomainReads(String name) {
    when(grants.findActive(context.grantId())).thenReturn(Optional.empty());
    assertThat(call(name, "{}").path("isError").asBoolean()).isTrue();
    verifyNoInteractions(projects, milestones, tasks, updates, users);
  }

  @Test
  @DisplayName("탈퇴한 멤버와 필요한 scope가 제거된 grant의 호출을 거부한다")
  void deniesRemovedMembershipAndReducedGrantScopes() {
    when(memberships.roleOf(workspaceId, userId)).thenReturn(Optional.empty());
    assertThat(call("list_projects", "{}").path("isError").asBoolean()).isTrue();
    when(memberships.roleOf(workspaceId, userId)).thenReturn(Optional.of(WorkspaceRole.MEMBER));
    when(grants.findActive(context.grantId()))
        .thenReturn(Optional.of(grant(List.of(McpScope.TASKS_READ.value()))));
    assertThat(call("list_projects", "{}").path("isError").asBoolean()).isTrue();
    verifyNoInteractions(projects, tasks);
  }

  @Test
  @DisplayName("다른 워크스페이스와 부족한 token scope의 호출을 조회 전에 거부한다")
  void rejectsMismatchedGrantIdentityAndMissingTokenScope() {
    McpAuthenticationContext wrongWorkspace =
        new McpAuthenticationContext(
            context.grantId(), userId, "client", UUID.randomUUID(), context.scopes());
    assertThat(
            service
                .call("list_projects", mapper.createObjectNode(), wrongWorkspace)
                .orElseThrow()
                .path("isError")
                .asBoolean())
        .isTrue();
    McpAuthenticationContext limited =
        new McpAuthenticationContext(
            context.grantId(), userId, "client", workspaceId, Set.of(McpScope.TASKS_READ.value()));
    assertThat(
            service
                .call("list_projects", mapper.createObjectNode(), limited)
                .orElseThrow()
                .path("isError")
                .asBoolean())
        .isTrue();
    verifyNoInteractions(projects);
  }

  @Test
  @DisplayName("프로젝트·멤버·마일스톤 목록은 기존 텍스트 응답을 유지한다")
  void preservesProjectMemberAndMilestoneText() {
    seed();
    assertThat(text(call("list_projects", "{}")))
        .isEqualTo("1 project(s):\n- PRJ-0003 Sprint [active]");
    assertThat(text(call("list_members", "{}")))
        .isEqualTo("1 member(s):\n- Alice <alice@example.com> (" + userId + ") [member]");
    assertThat(text(call("list_milestones", "{\"project\":\"prj-0003\"}")))
        .isEqualTo(
            "1 milestone(s):\n- Release ("
                + milestoneId
                + ") [active] · health: on_track · progress: 40% · version: 0 — PRJ-0003 Sprint · target: 2026-10-01");
  }

  @Test
  @DisplayName("태스크 목록 필터와 label 조회는 대소문자와 앞뒤 공백을 무시하고 상세에 활동 내역을 표시한다")
  void filtersTasksAndDisplaysDetailActivities() {
    seed();
    when(tasks.listPage(workspaceId, projectId, userId, false, "todo", null, null, 21))
        .thenAnswer(inv -> tasks.listPage(workspaceId, null, null, false, null, null, null, 21));
    when(tasks.listPage(workspaceId, null, userId, false, null, null, null, 21))
        .thenAnswer(inv -> tasks.listPage(workspaceId, null, null, false, null, null, null, 21));
    assertThat(
            text(
                call(
                    "list_tasks",
                    "{\"project\":\"sprint\",\"assignee\":\"me\",\"status\":\" TODO \"}")))
        .isEqualTo("1 task(s):\n- MOM-0991 · Read tools [todo] · version: 0 — PRJ-0003 Sprint");
    assertThat(text(call("list_tasks", "{\"assignee\":\"ALICE@example.com\"}")))
        .contains("MOM-0991");
    assertThat(text(call("list_tasks", "{\"status\":\"unknown\"}"))).isEqualTo("No tasks match.");
    assertThat(text(call("get_task", "{\"task\":\" mom-0991 \"}")))
        .isEqualTo(
            "MOM-0991 · Read tools\nstatus: todo · priority: medium · version: 0 · project: PRJ-0003 Sprint · milestone: Release · assignee: Alice · due: 2026-10-01\nurl: https://app.example.com/momens/projects/"
                + projectId
                + "?tab=tasks&task=MOM-0991\n\nDescription\n\nTotal activities: 1\n1 activity(s):\n- [2026-09-27 03:04 UTC] comment · Alice: Comment\nTo read activities, call list_task_updates with task: "
                + taskId);
    verify(tasks).findSnapshotByLabel(workspaceId, "MOM-0991");
  }

  @ParameterizedTest
  @DisplayName("활동 작성자 프로필을 한 번에 조회하고 프로필이나 이름이 없는 작성자도 활동을 유지한다")
  @NullSource
  @ValueSource(strings = {" "})
  void batchesActivityAuthorsAndPreservesMissingProfilesAndKinds(String missingName) {
    seed();
    UUID bobId = UUID.randomUUID();
    UUID missingId = UUID.randomUUID();
    UUID unnamedId = UUID.randomUUID();
    when(updates.listPage(taskId, null, null, 11))
        .thenReturn(
            List.of(
                activity(userId, "comment", "First"),
                activity(bobId, "update", "Progress"),
                activity(userId, "update", "Again"),
                activity(missingId, "comment", "Missing profile"),
                activity(unnamedId, "update", "No name"),
                activity(null, "comment", "Deleted author")));
    when(users.getProfiles(List.of(userId, bobId, missingId, unnamedId)))
        .thenReturn(
            List.of(
                new UserProfile(
                    userId,
                    "alice@example.com",
                    "Alice",
                    null,
                    null,
                    AvatarPreference.PHOTO,
                    now,
                    now,
                    false),
                new UserProfile(
                    bobId,
                    "bob@example.com",
                    "Bob",
                    null,
                    null,
                    AvatarPreference.PHOTO,
                    now,
                    now,
                    false),
                new UserProfile(
                    unnamedId,
                    "unnamed@example.com",
                    missingName,
                    null,
                    null,
                    AvatarPreference.PHOTO,
                    now,
                    now,
                    false)));

    assertThat(text(call("get_task", "{\"task\":\"MOM-0991\"}")))
        .contains(
            "6 activity(s):"
                + "\n- [2026-09-27 03:04 UTC] comment · Alice: First"
                + "\n- [2026-09-27 03:04 UTC] update · Bob: Progress"
                + "\n- [2026-09-27 03:04 UTC] update · Alice: Again"
                + "\n- [2026-09-27 03:04 UTC] comment · "
                + missingId
                + ": Missing profile"
                + "\n- [2026-09-27 03:04 UTC] update · "
                + unnamedId
                + ": No name"
                + "\n- [2026-09-27 03:04 UTC] comment · Unknown author: Deleted author")
        .doesNotContain("@example.com");
    verify(users).getProfiles(List.of(userId));
    verify(users, times(1)).getProfiles(List.of(userId, bobId, missingId, unnamedId));
    verifyNoMoreInteractions(users);
  }

  @Test
  @DisplayName("탈퇴한 사용자가 남긴 활동은 Former User (Deleted)로 표시한다")
  void labelsActivitiesOfDeletedUsers() {
    seed();
    UUID deletedId = UUID.randomUUID();
    when(updates.listPage(taskId, null, null, 11))
        .thenReturn(List.of(activity(deletedId, "comment", "Done")));
    when(users.getProfiles(List.of(deletedId)))
        .thenReturn(
            List.of(
                new UserProfile(
                    deletedId, null, null, null, null, AvatarPreference.PHOTO, now, now, true)));

    assertThat(text(call("get_task", "{\"task\":\"MOM-0991\"}")))
        .contains("comment · Former User (Deleted): Done");
  }

  @Test
  @DisplayName("탈퇴한 담당자는 Former User (Deleted)로 표시한다")
  void labelsDeletedAssignee() {
    seed();
    UUID deletedId = UUID.randomUUID();
    when(tasks.findSnapshotByLabel(workspaceId, "MOM-0991"))
        .thenReturn(
            Optional.of(
                new TaskSnapshot(
                    taskId,
                    workspaceId,
                    projectId,
                    null,
                    "MOM-0991",
                    "Read tools",
                    null,
                    "todo",
                    "medium",
                    List.of(),
                    deletedId,
                    List.of(),
                    null,
                    null,
                    now,
                    now,
                    0L,
                    "manual",
                    null)));
    when(memberships.roleOf(workspaceId, deletedId)).thenReturn(Optional.empty());
    when(users.getProfiles(List.of(deletedId)))
        .thenReturn(
            List.of(
                new UserProfile(
                    deletedId, null, null, null, null, AvatarPreference.PHOTO, now, now, true)));

    assertThat(text(call("get_task", "{\"task\":\"MOM-0991\"}")))
        .contains("assignee: Former User (Deleted)");
  }

  @Test
  @DisplayName("작성자 id가 없는 활동은 Unknown author로 표시하고 작성자를 조회하지 않는다")
  void preservesActivitiesWithoutAuthorIdsAndSkipsAuthorLookup() {
    seed();
    when(updates.listPage(taskId, null, null, 11))
        .thenReturn(
            List.of(activity(null, "comment", "Comment"), activity(null, "update", "Progress")));

    assertThat(text(call("get_task", "{\"task\":\"MOM-0991\"}")))
        .contains(
            "2 activity(s):"
                + "\n- [2026-09-27 03:04 UTC] comment · Unknown author: Comment"
                + "\n- [2026-09-27 03:04 UTC] update · Unknown author: Progress");
    verify(users).getProfiles(List.of(userId));
    verifyNoMoreInteractions(users);
  }

  @Test
  @DisplayName("멤버 목록을 읽은 뒤 탈퇴한 사용자는 담당자로 찾지 않고 멤버 목록에 id만 표시한다")
  void handlesMemberDeletedAfterMembershipRead() {
    seed();
    when(users.getProfiles(List.of(userId)))
        .thenReturn(
            List.of(
                new UserProfile(
                    userId, null, null, null, null, AvatarPreference.PHOTO, now, now, true)));

    for (String tool : List.of("list_tasks", "list_tasks_v2")) {
      assertThat(call(tool, "{\"assignee\":\"alice\"}").path("isError").asBoolean()).isTrue();
    }
    assertThat(text(call("list_members", "{}")))
        .isEqualTo("1 member(s):\n- " + userId + " [member]");
  }

  private TaskUpdateDetail activity(UUID authorId, String kind, String body) {
    return new TaskUpdateDetail(
        UUID.randomUUID(), workspaceId, projectId, taskId, authorId, body, kind, null, now, now);
  }

  @ParameterizedTest
  @DisplayName("v2는 미할당 별칭을 미할당 필터로 처리하고 list_tasks는 기존처럼 필터 없이 조회한다")
  @ValueSource(strings = {"none", "unassign", " UNASSIGNED "})
  void v2UnassignedAliasesPreserveLegacyContract(String alias) {
    String args = mapper.createObjectNode().put("assignee", alias).toString();
    call("list_tasks_v2", args);
    verify(tasks).listPage(workspaceId, null, null, true, null, null, null, 21);
    call("list_tasks", args);
    verify(tasks).listPage(workspaceId, null, null, false, null, null, null, 21);
  }

  @ParameterizedTest
  @DisplayName("v2는 me·이메일·이름·이름 일부로 담당자를 찾는다")
  @ValueSource(strings = {"me", " ALICE@example.com ", "alice", "Ali"})
  void v2ResolvesMemberReferences(String reference) {
    seed();
    call("list_tasks_v2", mapper.createObjectNode().put("assignee", reference).toString());
    verify(tasks).listPage(workspaceId, null, userId, false, null, null, null, 21);
  }

  @Test
  @DisplayName("첫 페이지에 없는 멤버는 다음 페이지를 조회해 담당자로 찾는다")
  void resolvesMemberBeyondFirstBatchWithoutCollectingWholeWorkspace() {
    List<WorkspaceMembershipDetail> first =
        IntStream.range(0, 100)
            .mapToObj(i -> new WorkspaceMembershipDetail(UUID.randomUUID(), "member", now, now))
            .toList();
    UUID target = UUID.randomUUID();
    when(memberships.listPage(workspaceId, null, null, 100)).thenReturn(first);
    when(memberships.listPage(workspaceId, now, first.getLast().userId(), 100))
        .thenReturn(List.of(new WorkspaceMembershipDetail(target, "member", now, now)));
    when(users.getProfiles(List.of(target)))
        .thenReturn(
            List.of(
                new UserProfile(
                    target,
                    "target@example.com",
                    "Target",
                    null,
                    null,
                    AvatarPreference.PHOTO,
                    now,
                    now,
                    false)));
    call("list_tasks_v2", "{\"assignee\":\"Target\"}");
    verify(tasks).listPage(workspaceId, null, target, false, null, null, null, 21);
    verify(memberships).listPage(workspaceId, now, first.getLast().userId(), 100);
  }

  @Test
  @DisplayName("v2는 프로젝트·미할당·상태 필터와 limit을 함께 reader에 전달한다")
  void pushesCombinedFiltersAndLimitToReader() {
    seed();
    call(
        "list_tasks_v2",
        "{\"project\":\"PRJ-0003\",\"assignee\":\"none\",\"status\":\" TODO \",\"limit\":3}");
    verify(tasks).listPage(workspaceId, projectId, null, true, "todo", null, null, 4);
  }

  @ParameterizedTest
  @ValueSource(strings = {"unknown", "", "  ", "in-progress", "progress"})
  @DisplayName("v2는 잘못된 상태를 수정 가능한 도구 오류로 반환한다")
  void v2RejectsInvalidStatusBeforeDomainReads(String status) {
    JsonNode result =
        call("list_tasks_v2", mapper.createObjectNode().put("status", status).toString());
    assertThat(result.path("isError").asBoolean()).isTrue();
    assertThat(text(result))
        .contains("Invalid status", "backlog, todo, in_progress, done, or cancelled");
    verifyNoInteractions(projects, tasks, users);
  }

  @Test
  @DisplayName("v2 상태 schema는 정규화 입력을 제한하지 않고 서버는 모든 도메인 상태를 허용한다")
  void v2SchemaAllowsNormalizedDomainStatuses() {
    JsonNode schema =
        service.list(context).stream()
            .filter(tool -> tool.name().equals("list_tasks_v2"))
            .findFirst()
            .orElseThrow()
            .inputSchema()
            .path("properties")
            .path("status");
    assertThat(schema.propertyNames()).containsExactlyInAnyOrder("type", "description");
    assertThat(schema.path("type").asText()).isEqualTo("string");
    for (TaskStatus status : TaskStatus.values()) {
      assertThat(schema.path("description").asText()).contains(status.value());
      for (String value :
          List.of(status.value(), " " + status.value().toUpperCase(Locale.ROOT) + " ")) {
        assertThat(
                call("list_tasks_v2", mapper.createObjectNode().put("status", value).toString())
                    .path("isError")
                    .asBoolean())
            .isFalse();
      }
    }
  }

  @Test
  @DisplayName("v2는 다른 워크스페이스와 부족한 scope의 호출을 조회 전에 거부한다")
  void v2RejectsWorkspaceAndScopeMismatch() {
    for (McpAuthenticationContext denied :
        List.of(
            new McpAuthenticationContext(
                context.grantId(), userId, "client", UUID.randomUUID(), context.scopes()),
            new McpAuthenticationContext(
                context.grantId(),
                userId,
                "client",
                workspaceId,
                Set.of(McpScope.PROJECTS_READ.value())))) {
      assertThat(
              service
                  .call("list_tasks_v2", mapper.createObjectNode(), denied)
                  .orElseThrow()
                  .path("isError")
                  .asBoolean())
          .isTrue();
    }
    verifyNoInteractions(projects, tasks, users);
  }

  @Test
  @DisplayName("v2는 탈퇴한 멤버와 읽기 scope가 제거된 grant를 거부한다")
  void v2RejectsRemovedMembershipAndGrantScope() {
    when(memberships.roleOf(workspaceId, userId)).thenReturn(Optional.empty());
    assertThat(call("list_tasks_v2", "{}").path("isError").asBoolean()).isTrue();
    when(memberships.roleOf(workspaceId, userId)).thenReturn(Optional.of(WorkspaceRole.MEMBER));
    when(grants.findActive(context.grantId()))
        .thenReturn(Optional.of(grant(List.of(McpScope.PROJECTS_READ.value()))));
    assertThat(call("list_tasks_v2", "{}").path("isError").asBoolean()).isTrue();
    verifyNoInteractions(projects, tasks, users);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"status\":null}",
        "{\"status\":42}",
        "{\"assignee\":null}",
        "{\"workspace_id\":\"other\"}"
      })
  @DisplayName("v2는 null·잘못된 타입·정의되지 않은 입력을 거부한다")
  void v2RejectsInvalidArgumentTypes(String args) {
    assertThat(call("list_tasks_v2", args).path("isError").asBoolean()).isTrue();
    verifyNoInteractions(projects, tasks, users);
  }

  @Test
  @DisplayName("태스크 id는 워크스페이스 범위로 조회하고 없으면 활동을 읽기 전에 거부한다")
  void taskLookupIsScopedBeforeReadingComments() {
    assertThat(call("get_task", "{\"task\":\"" + taskId + "\"}").path("isError").asBoolean())
        .isTrue();
    verify(tasks).findSnapshotInWorkspace(workspaceId, taskId);
    verifyNoInteractions(updates, projects, milestones, users, workspaces);
  }

  @ParameterizedTest
  @DisplayName("삭제된 프로젝트의 태스크는 id나 label로 조회해도 활동을 읽기 전에 거부한다")
  @ValueSource(booleans = {false, true})
  void rejectsTaskInDeletedProjectBeforeReadingComments(boolean useId) {
    seed();
    TaskSnapshot task =
        tasks.listPage(workspaceId, null, null, false, null, null, null, 21).getFirst();
    when(tasks.findSnapshotInWorkspace(workspaceId, taskId)).thenReturn(Optional.of(task));
    when(projects.listByIds(workspaceId, List.of(projectId))).thenReturn(List.of());
    String reference = useId ? taskId.toString() : "mom-0991";

    JsonNode result = call("get_task", "{\"task\":\"" + reference + "\"}");

    assertThat(result.path("isError").asBoolean()).isTrue();
    assertThat(text(result)).isEqualTo("No task in this workspace: " + reference);
    verifyNoInteractions(updates, milestones, users, workspaces);
  }

  @Test
  @DisplayName("알 수 없는 도구는 빈 결과를, 잘못된 인자는 도구 오류를 반환한다")
  void distinguishesUnknownToolsFromInvalidArguments() {
    assertThat(service.call("create_task", mapper.createObjectNode(), context)).isEmpty();
    assertThat(call("get_task", "{}").path("isError").asBoolean()).isTrue();
    assertThat(call("list_tasks", "{\"status\":42}").path("isError").asBoolean()).isTrue();
    assertThat(call("list_projects", "{\"workspace_id\":\"other\"}").path("isError").asBoolean())
        .isTrue();
    verifyNoInteractions(projects, tasks);
  }

  @Test
  @DisplayName("빈 목록은 기존 안내 문구를 반환한다")
  void emptyListsKeepLegacyMessages() {
    assertThat(text(call("list_projects", "{}"))).isEqualTo("No projects in this workspace yet.");
    assertThat(text(call("list_members", "{}"))).isEqualTo("No members found.");
    assertThat(text(call("list_milestones", "{}"))).isEqualTo("No milestones match.");
    assertThat(text(call("list_tasks", "{}"))).isEqualTo("No tasks match.");
  }

  @Test
  @DisplayName("프로젝트 이름이 모호하거나 이름보다 긴 입력이면 거부하고 key로는 찾는다")
  void projectResolutionDoesNotLetLongInputMatchShortNameAndRejectsAmbiguity() {
    seed();
    ProjectDetail first = projects.listByIds(workspaceId, List.of(projectId)).getFirst();
    ProjectDetail duplicate =
        new ProjectDetail(
            UUID.randomUUID(),
            workspaceId,
            "PRJ-0004",
            "Sprint",
            null,
            "active",
            userId,
            List.of(userId),
            null,
            "planned",
            null,
            0,
            0,
            null,
            null,
            now,
            now);
    when(projects.findReferenceCandidates(eq(workspaceId), any(), anyString()))
        .thenReturn(List.of(first, duplicate));
    when(tasks.listPage(workspaceId, projectId, null, false, null, null, null, 21))
        .thenAnswer(inv -> tasks.listPage(workspaceId, null, null, false, null, null, null, 21));
    assertThat(call("list_tasks", "{\"project\":\"Sprint\"}").path("isError").asBoolean()).isTrue();
    assertThat(call("list_tasks", "{\"project\":\"Sprint extended\"}").path("isError").asBoolean())
        .isTrue();
    assertThat(text(call("list_tasks", "{\"project\":\"PRJ-0003\"}"))).contains("MOM-0991");
    assertThat(
            call("list_tasks", "{\"project\":\"" + UUID.randomUUID() + "\"}")
                .path("isError")
                .asBoolean())
        .isTrue();
  }

  @Test
  @DisplayName("같은 이메일의 멤버가 둘이면 이메일 담당자 참조를 거부한다")
  void duplicateEmailAssigneeRequiresId() {
    UUID otherUserId = UUID.randomUUID();
    when(memberships.listPage(workspaceId, null, null, 100))
        .thenReturn(
            List.of(
                new WorkspaceMembershipDetail(userId, "member", now, now),
                new WorkspaceMembershipDetail(otherUserId, "member", now, now)));
    when(users.getProfiles(List.of(userId, otherUserId)))
        .thenReturn(
            List.of(
                new UserProfile(
                    userId,
                    "alice@example.com",
                    "Alice",
                    null,
                    null,
                    AvatarPreference.PHOTO,
                    now,
                    now,
                    false),
                new UserProfile(
                    otherUserId,
                    "alice@example.com",
                    "Bob",
                    null,
                    null,
                    AvatarPreference.PHOTO,
                    now,
                    now,
                    false)));
    JsonNode result = call("list_tasks", "{\"assignee\":\"alice@example.com\"}");
    assertThat(result.path("isError").asBoolean()).isTrue();
    assertThat(text(result)).isEqualTo("This reference matches several members — use their id");
    verifyNoInteractions(tasks);
  }

  @ParameterizedTest
  @DisplayName("여러 멤버에 해당하는 담당자 참조는 거부하고 이메일로는 찾는다")
  @ValueSource(strings = {"Alice", "Ali"})
  void ambiguousAssigneeRequiresEmail(String reference) {
    UUID otherUserId = UUID.randomUUID();
    when(memberships.listPage(workspaceId, null, null, 100))
        .thenReturn(
            List.of(
                new WorkspaceMembershipDetail(userId, "member", now, now),
                new WorkspaceMembershipDetail(otherUserId, "member", now, now)));
    when(users.getProfiles(List.of(userId, otherUserId)))
        .thenReturn(
            List.of(
                new UserProfile(
                    userId,
                    "alice@example.com",
                    "Alice",
                    null,
                    null,
                    AvatarPreference.PHOTO,
                    now,
                    now,
                    false),
                new UserProfile(
                    otherUserId,
                    "other@example.com",
                    "Alice",
                    null,
                    null,
                    AvatarPreference.PHOTO,
                    now,
                    now,
                    false)));
    JsonNode result = call("list_tasks", "{\"assignee\":\"" + reference + "\"}");
    assertThat(result.path("isError").asBoolean()).isTrue();
    assertThat(text(result))
        .isEqualTo("This reference matches several members — use their email or id");
    verifyNoInteractions(tasks);
    assertThat(
            call("list_tasks", "{\"assignee\":\"alice@example.com\"}").path("isError").asBoolean())
        .isFalse();
    verify(tasks).listPage(workspaceId, null, userId, false, null, null, null, 21);
  }

  @Test
  @DisplayName("선택 필드가 없는 태스크는 최소 텍스트로 표시한다")
  void taskWithoutOptionalFieldsKeepsMinimalText() {
    seed();
    TaskSnapshot task =
        new TaskSnapshot(
            taskId,
            workspaceId,
            projectId,
            null,
            null,
            "Read tools",
            null,
            "todo",
            "medium",
            List.of(),
            null,
            List.of(),
            null,
            null,
            now,
            now,
            0L,
            "manual",
            null);
    when(tasks.findSnapshotInWorkspace(workspaceId, taskId)).thenReturn(Optional.of(task));
    when(tasks.listPage(workspaceId, null, null, false, null, null, null, 21))
        .thenReturn(List.of(task));
    when(updates.listPage(taskId, null, null, 11)).thenReturn(List.of());
    JsonNode detail = call("get_task", "{\"task\":\"" + taskId + "\"}");
    assertThat(detail.path("isError").asBoolean()).isFalse();
    assertThat(text(detail))
        .isEqualTo(
            taskId
                + " · Read tools\nstatus: todo · priority: medium · version: 0 · project: PRJ-0003 Sprint\nurl: https://app.example.com/momens/projects/"
                + projectId
                + "?tab=tasks&task="
                + taskId
                + "\n\nTotal activities: 1\nNo activities.\nTo read activities, call list_task_updates with task: "
                + taskId);
    assertThat(text(call("list_tasks", "{}")))
        .isEqualTo(
            "1 task(s):\n- " + taskId + " · Read tools [todo] · version: 0 — PRJ-0003 Sprint");
    verifyNoInteractions(milestones, users);
  }

  @ParameterizedTest
  @DisplayName("다음 페이지 확인용 행의 프로젝트는 조회하지 않고 cursor는 마지막 표시 행을 가리킨다")
  @ValueSource(strings = {"list_tasks", "list_tasks_v2", "list_milestones"})
  void skipsLookaheadProjectButKeepsCursorAtLastDisplayedRow(String tool) {
    seed();
    UUID secondId = UUID.randomUUID();
    UUID lookaheadProject = UUID.randomUUID();
    if (tool.equals("list_milestones")) {
      when(milestones.listPage(List.of(projectId), null, null, 3))
          .thenReturn(
              List.of(
                  milestoneForProject(milestoneId, projectId),
                  milestoneForProject(secondId, projectId),
                  milestoneForProject(UUID.randomUUID(), lookaheadProject)));
    } else {
      when(tasks.listPage(workspaceId, null, null, false, null, null, null, 3))
          .thenReturn(
              List.of(
                  taskForProject(taskId, projectId),
                  taskForProject(secondId, projectId),
                  taskForProject(UUID.randomUUID(), lookaheadProject)));
    }
    String output = text(call(tool, "{\"limit\":2}"));
    assertThat(output)
        .contains("2 " + (tool.equals("list_milestones") ? "milestone" : "task") + "(s)");
    verify(projects).listByIds(workspaceId, List.of(projectId));
    verifyNoMoreInteractions(projects);
    var args =
        mapper
            .createObjectNode()
            .put("limit", 2)
            .put("cursor", output.substring(output.lastIndexOf("cursor: ") + 8));
    assertThat(McpReadPage.parse(tool, args, context).id()).isEqualTo(secondId);
  }

  @Test
  @DisplayName("다음 페이지 확인용 멤버의 프로필은 조회하지 않는다")
  void skipsLookaheadMemberProfile() {
    seed();
    UUID lookaheadUser = UUID.randomUUID();
    when(memberships.listPage(workspaceId, null, null, 2))
        .thenReturn(
            List.of(
                new WorkspaceMembershipDetail(userId, "member", now, now),
                new WorkspaceMembershipDetail(lookaheadUser, "member", now, now)));
    String output = text(call("list_members", "{\"limit\":1}"));
    assertThat(output)
        .contains("1 member(s)", "Alice", "cursor:")
        .doesNotContain(lookaheadUser.toString());
    verify(users).getProfiles(List.of(userId));
    verifyNoMoreInteractions(users);
  }

  @ParameterizedTest
  @DisplayName("다음 페이지 확인용 활동의 작성자는 조회하지 않는다")
  @ValueSource(strings = {"get_task", "list_task_updates"})
  void skipsLookaheadActivityAuthor(String tool) {
    seed();
    int limit = tool.equals("get_task") ? 10 : 1;
    List<TaskUpdateDetail> activities = new ArrayList<>();
    for (int i = 0; i < limit; i++) {
      activities.add(activity(userId, "comment", "Shown " + i));
    }
    activities.add(activity(UUID.randomUUID(), "comment", "Lookahead"));
    when(updates.listPage(taskId, null, null, limit + 1)).thenReturn(activities);
    String args = mapper.createObjectNode().put("task", "MOM-0991").toString();
    if (tool.equals("list_task_updates")) {
      args = mapper.createObjectNode().put("task", "MOM-0991").put("limit", limit).toString();
    }
    String output = text(call(tool, args));
    assertThat(output).contains(limit + " activity(s)", "cursor:").doesNotContain("Lookahead");
    verify(users, times(tool.equals("get_task") ? 2 : 1)).getProfiles(List.of(userId));
    verifyNoMoreInteractions(users);
    if (tool.equals("list_task_updates")) {
      verify(projectAccess).workspaceIdOf(projectId);
      verifyNoInteractions(projects);
    }
  }

  @ParameterizedTest
  @DisplayName("프로젝트가 없거나 다른 워크스페이스에 속하면 활동을 읽기 전에 거부한다")
  @ValueSource(booleans = {false, true})
  void activityListRejectsMissingOrForeignParentBeforeReadingActivities(boolean foreignWorkspace) {
    seed();
    when(projectAccess.workspaceIdOf(projectId))
        .thenReturn(foreignWorkspace ? Optional.of(UUID.randomUUID()) : Optional.empty());
    JsonNode result = call("list_task_updates", "{\"task\":\"MOM-0991\"}");
    assertThat(result.path("isError").asBoolean()).isTrue();
    assertThat(text(result)).isEqualTo("No task in this workspace: MOM-0991");
    verifyNoInteractions(updates, projects, users);
  }

  private TaskSnapshot taskForProject(UUID id, UUID parentId) {
    return new TaskSnapshot(
        id,
        workspaceId,
        parentId,
        null,
        null,
        "Task",
        null,
        "todo",
        "medium",
        List.of(),
        null,
        List.of(),
        null,
        null,
        now,
        now,
        0L,
        "manual",
        null);
  }

  private MilestoneDetail milestoneForProject(UUID id, UUID parentId) {
    return new MilestoneDetail(
        id,
        parentId,
        "Milestone",
        null,
        null,
        "active",
        List.of(),
        "on_track",
        0,
        null,
        null,
        now,
        now,
        0L);
  }

  private McpGrantDetail grant(List<String> scopes) {
    return new McpGrantDetail(
        context.grantId(), userId, "client", workspaceId, scopes, now, null, now);
  }

  private void seed() {
    when(projectAccess.workspaceIdOf(projectId)).thenReturn(Optional.of(workspaceId));
    ProjectDetail project =
        new ProjectDetail(
            projectId,
            workspaceId,
            "PRJ-0003",
            "Sprint",
            null,
            "active",
            userId,
            List.of(userId),
            null,
            "planned",
            null,
            0,
            0,
            null,
            null,
            now,
            now);
    TaskSnapshot task =
        new TaskSnapshot(
            taskId,
            workspaceId,
            projectId,
            milestoneId,
            "MOM-0991",
            "Read tools",
            "Description",
            "todo",
            "medium",
            List.of(),
            userId,
            List.of(),
            null,
            LocalDate.parse("2026-10-01"),
            now,
            now,
            0L,
            "manual",
            null);
    when(projects.listByIds(workspaceId, List.of(projectId))).thenReturn(List.of(project));
    when(projects.listPage(workspaceId, null, null, 21)).thenReturn(List.of(project));
    when(projects.findReferenceCandidates(eq(workspaceId), any(), anyString()))
        .thenReturn(List.of(project));
    when(memberships.listPage(workspaceId, null, null, 21))
        .thenAnswer(inv -> memberships.listPage(workspaceId, null, null, 100));
    when(projectAccess.listByWorkspaceIds(List.of(workspaceId)))
        .thenReturn(List.of(new ProjectSnapshot(projectId, workspaceId, "Sprint", null, null)));
    when(milestones.listPage(eq(List.of(projectId)), isNull(), isNull(), eq(21)))
        .thenAnswer(inv -> milestones.listByIds(List.of(projectId), List.of(milestoneId)));
    when(updates.countByTaskId(taskId)).thenReturn(1L);
    when(tasks.listPage(workspaceId, null, null, false, null, null, null, 21))
        .thenReturn(List.of(task));
    when(tasks.findSnapshotByLabel(workspaceId, "MOM-0991")).thenReturn(Optional.of(task));
    when(memberships.listPage(workspaceId, null, null, 100))
        .thenReturn(List.of(new WorkspaceMembershipDetail(userId, "member", now, now)));
    when(users.getProfiles(List.of(userId)))
        .thenReturn(
            List.of(
                new UserProfile(
                    userId,
                    "alice@example.com",
                    "Alice",
                    null,
                    null,
                    AvatarPreference.PHOTO,
                    now,
                    now,
                    false)));
    when(milestones.listByIds(List.of(projectId), List.of(milestoneId)))
        .thenReturn(
            List.of(
                new MilestoneDetail(
                    milestoneId,
                    projectId,
                    "Release",
                    null,
                    LocalDate.parse("2026-10-01"),
                    "active",
                    List.of(),
                    "on_track",
                    40,
                    null,
                    null,
                    now,
                    now,
                    0L)));
    when(updates.listPage(taskId, null, null, 11))
        .thenReturn(
            List.of(
                new TaskUpdateDetail(
                    UUID.randomUUID(),
                    workspaceId,
                    projectId,
                    taskId,
                    userId,
                    "Comment",
                    "comment",
                    null,
                    now,
                    now)));
  }

  private JsonNode call(String name, String args) {
    return service.call(name, mapper.readTree(args), context).orElseThrow();
  }

  private static String text(JsonNode result) {
    assertThat(result.path("resultType").asText()).isEqualTo("complete");
    return result.path("content").get(0).path("text").asText();
  }
}
