package works.momens.server.mcp.tools.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.OptimisticLockingFailureException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.mcp.configuration.McpWebProperties;
import works.momens.server.mcp.grant.McpGrantDetail;
import works.momens.server.mcp.grant.McpGrantReader;
import works.momens.server.mcp.grant.McpScope;
import works.momens.server.mcp.transport.McpAuthenticationContext;
import works.momens.server.mcp.transport.McpToolDefinition;
import works.momens.server.project.core.CreateProjectCommand;
import works.momens.server.project.core.ProjectCreator;
import works.momens.server.project.core.ProjectDetail;
import works.momens.server.project.core.ProjectDetailReader;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectHealthStatus;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.core.ProjectStatus;
import works.momens.server.project.core.ProjectWriter;
import works.momens.server.project.core.UpdateProjectCommand;
import works.momens.server.project.milestone.CreateMilestoneCommand;
import works.momens.server.project.milestone.MilestoneDetail;
import works.momens.server.project.milestone.MilestoneReader;
import works.momens.server.project.milestone.MilestoneWriter;
import works.momens.server.project.milestone.UpdateMilestoneCommand;
import works.momens.server.project.task.CreateTaskCommand;
import works.momens.server.project.task.PatchTaskCommand;
import works.momens.server.project.task.TaskPolicy;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.TaskWriter;
import works.momens.server.project.taskupdate.CreateTaskUpdateCommand;
import works.momens.server.project.taskupdate.TaskUpdateKind;
import works.momens.server.project.taskupdate.TaskUpdateReader;
import works.momens.server.project.taskupdate.TaskUpdateWriter;
import works.momens.server.user.AvatarPreference;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;
import works.momens.server.workspace.core.WorkspaceDetail;
import works.momens.server.workspace.core.WorkspaceReader;
import works.momens.server.workspace.membership.WorkspaceMembershipDetail;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

class McpWriteToolServiceTest {
  private final WorkspaceReader workspaces = mock(WorkspaceReader.class);
  private final McpTaskLinks links =
      new McpTaskLinks(new McpWebProperties(URI.create("https://app.example.com")), workspaces);
  private final ObjectMapper mapper = new ObjectMapper();
  private final McpGrantReader grants = mock(McpGrantReader.class);
  private final WorkspaceMembershipReader memberships = mock(WorkspaceMembershipReader.class);
  private final UserService users = mock(UserService.class);
  private final ProjectDetailReader projects = mock(ProjectDetailReader.class);
  private final ProjectCreator projectCreator = mock(ProjectCreator.class);
  private final ProjectWriter projectWriter = mock(ProjectWriter.class);
  private final MilestoneReader milestones = mock(MilestoneReader.class);
  private final TaskReader tasks = mock(TaskReader.class);
  private final TaskWriter taskWriter = mock(TaskWriter.class);
  private final MilestoneWriter milestoneWriter = mock(MilestoneWriter.class);
  private final TaskUpdateWriter updates = mock(TaskUpdateWriter.class);
  private final UUID workspaceId = UUID.randomUUID();
  private final UUID userId = UUID.randomUUID();
  private final UUID projectId = UUID.randomUUID();
  private final UUID taskId = UUID.randomUUID();
  private final UUID milestoneId = UUID.randomUUID();
  private final Instant now = Instant.parse("2026-09-28T03:04:00Z");
  private final McpAuthenticationContext context =
      new McpAuthenticationContext(
          UUID.randomUUID(),
          userId,
          "client",
          workspaceId,
          Arrays.stream(McpScope.values()).map(McpScope::value).collect(Collectors.toSet()));
  private McpWriteToolService writes;
  private McpToolService service;

  @BeforeEach
  void setup() throws Exception {
    when(workspaces.findById(workspaceId))
        .thenReturn(
            Optional.of(new WorkspaceDetail(workspaceId, "Momens", "momens", null, now, now)));
    writes =
        new McpWriteToolService(
            mapper,
            grants,
            memberships,
            new McpProjectToolService(memberships, projects, projectCreator, projectWriter),
            new McpTaskToolService(
                memberships, users, projects, milestones, tasks, taskWriter, updates, links),
            new McpMilestoneToolService(projects, milestones, milestoneWriter));
    service =
        new McpToolService(
            new McpReadToolService(
                mapper,
                grants,
                memberships,
                users,
                projects,
                mock(ProjectReader.class),
                milestones,
                tasks,
                mock(TaskUpdateReader.class),
                links),
            writes,
            mapper);
    when(grants.findActive(context.grantId())).thenReturn(Optional.of(grant(context.scopes())));
    when(memberships.roleOf(workspaceId, userId)).thenReturn(Optional.of(WorkspaceRole.MEMBER));
  }

  @Test
  @DisplayName("쓰기 도구 schema는 golden과 일치하고 통합 목록은 이름순 정렬과 scope 필터를 적용한다")
  void catalogMatchesGoldenAndCombinedCatalogIsSortedAndScopeFiltered() throws Exception {
    ArrayNode actual = mapper.createArrayNode();
    for (McpToolDefinition tool : writes.list(context)) {
      actual
          .addObject()
          .put("name", tool.name())
          .put("description", tool.description())
          .set("inputSchema", tool.inputSchema());
    }
    try (InputStream input =
        new ClassPathResource("mcp/write-tools-golden.json").getInputStream()) {
      assertThat(actual).isEqualTo(mapper.readTree(input));
    }
    assertThat(service.list(context))
        .extracting(McpToolDefinition::name)
        .containsExactly(
            "create_comment",
            "create_milestone",
            "create_project",
            "create_task",
            "delete_milestone",
            "get_task",
            "list_members",
            "list_milestones",
            "list_projects",
            "list_task_updates",
            "list_tasks",
            "list_tasks_v2",
            "update_milestone",
            "update_project",
            "update_task");
    assertThat(service.list(context)).isEqualTo(service.list(context));
    ((ObjectNode) writes.list(context).getFirst().inputSchema()).put("type", "array");
    assertThat(writes.list(context).getFirst().inputSchema().path("type").asText())
        .isEqualTo("object");
    assertThat(service.list(withScopes(Set.of(McpScope.TASKS_WRITE.value()))))
        .extracting(McpToolDefinition::name)
        .containsExactly("create_comment", "create_task", "update_task");
    assertThat(service.list(withScopes(Set.of(McpScope.MILESTONES_WRITE.value()))))
        .extracting(McpToolDefinition::name)
        .containsExactly("create_milestone", "delete_milestone", "update_milestone");
    assertThat(service.list(withScopes(Set.of(McpScope.PROJECTS_WRITE.value()))))
        .extracting(McpToolDefinition::name)
        .containsExactly("create_project", "update_project");
    assertThat(service.call("unknown", mapper.createObjectNode(), context)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "create_project",
        "update_project",
        "create_task",
        "update_task",
        "create_comment",
        "create_milestone",
        "update_milestone",
        "delete_milestone"
      })
  @DisplayName("철회된 grant는 도메인 접근 전에 모든 쓰기 도구 호출을 차단한다")
  void revokedGrantBlocksAllWritesBeforeDomainAccess(String name) {
    when(grants.findActive(context.grantId())).thenReturn(Optional.empty());
    JsonNode result = call(name, "{}");
    assertThat(result.path("isError").asBoolean()).isTrue();
    assertThat(text(result)).isEqualTo("You don't have access to this tool.");
    verifyNoInteractions(
        projects,
        projectCreator,
        projectWriter,
        tasks,
        milestones,
        users,
        taskWriter,
        milestoneWriter,
        updates);
  }

  @ParameterizedTest
  @ValueSource(strings = {"membership", "scope", "user", "client", "workspace", "token_scope"})
  @DisplayName("쓰기 호출마다 membership·grant 정보와 token scope를 재검증한다")
  void revalidatesEveryAuthorizationDimension(String dimension) {
    McpGrantDetail grant = grant(context.scopes());
    switch (dimension) {
      case "membership" ->
          when(memberships.roleOf(workspaceId, userId)).thenReturn(Optional.empty());
      case "scope" -> grant = grant(Set.of(McpScope.TASKS_READ.value()));
      case "user" ->
          grant =
              new McpGrantDetail(
                  context.grantId(),
                  UUID.randomUUID(),
                  "client",
                  workspaceId,
                  grant.scopes(),
                  now,
                  null,
                  now);
      case "client" ->
          grant =
              new McpGrantDetail(
                  context.grantId(), userId, "other", workspaceId, grant.scopes(), now, null, now);
      case "workspace" ->
          grant =
              new McpGrantDetail(
                  context.grantId(),
                  userId,
                  "client",
                  UUID.randomUUID(),
                  grant.scopes(),
                  now,
                  null,
                  now);
      default -> {}
    }
    when(grants.findActive(context.grantId())).thenReturn(Optional.of(grant));
    McpAuthenticationContext caller =
        dimension.equals("token_scope") ? withScopes(Set.of(McpScope.TASKS_READ.value())) : context;
    JsonNode result = service.call("create_task", mapper.readTree("{}"), caller).orElseThrow();
    assertThat(result.path("isError").asBoolean()).isTrue();
    assertThat(text(result)).isEqualTo("You don't have access to this tool.");
    verifyNoInteractions(projects, tasks, milestones, taskWriter, milestoneWriter, updates);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "{\"project\":\"p\",\"title\":\" \"}",
        "{\"project\":\"p\",\"title\":null}",
        "{\"project\":\"p\",\"title\":42}",
        "{\"project\":\"p\",\"title\":\"t\",\"extra\":true}",
        "[]"
      })
  @DisplayName("입력 schema에 맞지 않는 요청은 writer 호출 전에 거부한다")
  void invalidShapeCannotReachWriter(String args) {
    assertThat(call("create_task", args).path("isError").asBoolean()).isTrue();
    verifyNoInteractions(projects, taskWriter);
  }

  @Test
  @DisplayName("최대 길이와 같은 제목은 writer까지 전달한다")
  void titleAtMaxLengthReachesWriter() {
    seed();
    when(taskWriter.create(any())).thenReturn(task());
    String atMaxLength = "가".repeat(TaskPolicy.TITLE_MAX_LENGTH);
    ObjectNode create =
        mapper.createObjectNode().put("project", "prj-0003").put("title", atMaxLength);

    assertThat(call("create_task", create.toString()).path("isError").asBoolean()).isFalse();
    ArgumentCaptor<CreateTaskCommand> command = ArgumentCaptor.forClass(CreateTaskCommand.class);
    verify(taskWriter).create(command.capture());
    assertThat(command.getValue().title()).isEqualTo(atMaxLength);
    assertThat(command.getValue().creatorId()).isEqualTo(userId);
  }

  @Test
  @DisplayName("최대 길이를 초과한 제목은 writer 호출 전에 거부한다")
  void titleOverMaxLengthCannotReachWriter() {
    String overMaxLength = "가".repeat(TaskPolicy.TITLE_MAX_LENGTH + 1);
    ObjectNode create = mapper.createObjectNode().put("project", "p").put("title", overMaxLength);
    ObjectNode update =
        mapper.createObjectNode().put("task", "MOM-0993").put("title", overMaxLength);

    assertThat(call("create_task", create.toString()).path("isError").asBoolean()).isTrue();
    assertThat(call("update_task", update.toString()).path("isError").asBoolean()).isTrue();
    verifyNoInteractions(projects, taskWriter);
  }

  @Test
  @DisplayName("쓰기 도구 schema의 제목 최대 길이가 서버 상수와 일치한다")
  void writeToolSchemaDeclaresTaskPolicyTitleMaxLength() throws Exception {
    try (InputStream input = new ClassPathResource("mcp/write-tools.json").getInputStream()) {
      JsonNode tools = mapper.readTree(input);
      for (String name : List.of("create_task", "update_task")) {
        JsonNode title =
            tools
                .valueStream()
                .filter(tool -> tool.path("name").asText().equals(name))
                .findFirst()
                .orElseThrow()
                .path("inputSchema")
                .path("properties")
                .path("title");
        assertThat(title.path("maxLength").asInt()).isEqualTo(TaskPolicy.TITLE_MAX_LENGTH);
      }
    }
  }

  @Test
  @DisplayName("쓰기 scope만으로 기존 기본값과 참조 해석을 적용해 태스크를 생성한다")
  void createsTaskWithLegacyDefaultsAndReferencesUsingWriteScopeAlone() {
    seed();
    when(taskWriter.create(any())).thenReturn(task());
    JsonNode result =
        service
            .call(
                "create_task",
                mapper.readTree(
                    """
                    {"project":"prj-0003","title":" Write tools ","assignee":"me","milestone":"Release"}
                    """),
                withScopes(Set.of(McpScope.TASKS_WRITE.value())))
            .orElseThrow();
    assertThat(text(result))
        .isEqualTo(
            "Created MOM-0993 · Write tools\nproject: PRJ-0003 Sprint · status: todo · priority: medium · milestone: Release · due: 2026-10-01 · version: 0\nurl: https://app.example.com/momens/projects/"
                + projectId
                + "?tab=tasks&task=MOM-0993");
    ArgumentCaptor<CreateTaskCommand> command = ArgumentCaptor.forClass(CreateTaskCommand.class);
    verify(taskWriter).create(command.capture());
    assertThat(command.getValue().workspaceId()).isEqualTo(workspaceId);
    assertThat(command.getValue().projectId()).isEqualTo(projectId);
    assertThat(command.getValue().title()).isEqualTo("Write tools");
    assertThat(command.getValue().status()).isEqualTo(TaskStatus.BACKLOG);
    assertThat(command.getValue().priority()).isEqualTo(TaskPriority.MEDIUM);
    assertThat(command.getValue().assigneeId()).isEqualTo(userId);
    assertThat(command.getValue().milestoneId()).isEqualTo(milestoneId);
  }

  @ParameterizedTest
  @CsvSource({"progress,med", "in-progress,MED", "IN_PROGRESS,medium"})
  @DisplayName("태스크 상태와 우선순위의 기존 별칭을 유지한다")
  void preservesTaskStatusAndPriorityAliases(String status, String priority) {
    seed();
    when(taskWriter.patch(any())).thenReturn(task());
    assertThat(
            call(
                    "update_task",
                    mapper.writeValueAsString(
                        Map.of("task", "mom-0993", "status", status, "priority", priority)))
                .path("isError")
                .asBoolean())
        .isFalse();
    ArgumentCaptor<PatchTaskCommand> command = ArgumentCaptor.forClass(PatchTaskCommand.class);
    verify(taskWriter).patch(command.capture());
    assertThat(command.getValue().status()).isEqualTo(TaskStatus.IN_PROGRESS);
    assertThat(command.getValue().priority()).isEqualTo(TaskPriority.MEDIUM);
  }

  @Test
  @DisplayName("태스크 수정에서 생략한 필드와 명시적으로 삭제한 필드를 구분한다")
  void separatesOmittedFieldsFromExplicitClears() {
    seed();
    when(taskWriter.patch(any())).thenReturn(task());
    call(
        "update_task",
        "{\"task\":\"mom-0993\",\"description\":\"\",\"due_date\":\"\",\"assignee\":\"none\",\"milestone\":\"remove\"}");
    ArgumentCaptor<PatchTaskCommand> command = ArgumentCaptor.forClass(PatchTaskCommand.class);
    verify(taskWriter).patch(command.capture());
    PatchTaskCommand patch = command.getValue();
    assertThat(patch.descriptionSet()).isTrue();
    assertThat(patch.description()).isNull();
    assertThat(patch.dueDateSet()).isTrue();
    assertThat(patch.dueDate()).isNull();
    assertThat(patch.assigneeSet()).isTrue();
    assertThat(patch.assigneeId()).isNull();
    assertThat(patch.milestoneSet()).isTrue();
    assertThat(patch.milestoneId()).isNull();
    assertThat(patch.titleSet()).isFalse();
    assertThat(patch.statusSet()).isFalse();
    assertThat(patch.prioritySet()).isFalse();
  }

  @Test
  @DisplayName("태스크 수정에서 생략한 선택 필드는 삭제하지 않는다")
  void omittedOptionalFieldsAreNotCleared() {
    seed();
    when(taskWriter.patch(any())).thenReturn(task());
    assertThat(text(call("update_task", "{\"task\":\"mom-0993\"}")))
        .endsWith(
            "\nurl: https://app.example.com/momens/projects/"
                + projectId
                + "?tab=tasks&task=MOM-0993");
    ArgumentCaptor<PatchTaskCommand> command = ArgumentCaptor.forClass(PatchTaskCommand.class);
    verify(taskWriter).patch(command.capture());
    assertThat(command.getValue().descriptionSet()).isFalse();
    assertThat(command.getValue().dueDateSet()).isFalse();
    assertThat(command.getValue().assigneeSet()).isFalse();
    assertThat(command.getValue().milestoneSet()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"status\":\"blocked\"}",
        "{\"priority\":\"p1\"}",
        "{\"due_date\":\"2026-02-30\"}",
        "{\"due_date\":\"2026-1-01\"}",
        "{\"description\":null}",
        "{\"milestone\":\"absent\"}",
        "{\"assignee\":\"absent\"}"
      })
  @DisplayName("잘못된 태스크 값이나 참조는 writer 호출 전에 거부한다")
  void invalidTaskValuesCannotReachWriter(String fields) {
    seed();
    ObjectNode args = (ObjectNode) mapper.readTree(fields);
    args.put("task", "MOM-0993");
    assertThat(call("update_task", args.toString()).path("isError").asBoolean()).isTrue();
    verifyNoInteractions(taskWriter);
  }

  @Test
  @DisplayName("같은 이메일의 멤버가 둘이면 이메일 담당자 참조를 writer 호출 전에 거부한다")
  void duplicateEmailAssigneeCannotReachWriter() {
    seed();
    UUID otherUserId = UUID.randomUUID();
    when(memberships.listMembershipDetails(workspaceId))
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
    JsonNode result =
        call("update_task", "{\"task\":\"MOM-0993\",\"assignee\":\"alice@example.com\"}");
    assertThat(result.path("isError").asBoolean()).isTrue();
    assertThat(text(result)).isEqualTo("This reference matches several members — use their id");
    verifyNoInteractions(taskWriter);
  }

  @Test
  @DisplayName("멤버 목록을 읽은 뒤 탈퇴한 사용자는 담당자로 지정하지 않고 writer 호출 전에 거부한다")
  void deletedAssigneeCannotReachWriter() {
    seed();
    when(users.getProfiles(List.of(userId)))
        .thenReturn(
            List.of(
                new UserProfile(
                    userId, null, null, null, null, AvatarPreference.PHOTO, now, now, true)));

    for (String reference : List.of("alice", userId.toString())) {
      String args = "{\"task\":\"MOM-0993\",\"assignee\":\"" + reference + "\"}";
      assertThat(call("update_task", args).path("isError").asBoolean()).isTrue();
    }
    verifyNoInteractions(taskWriter);
  }

  @ParameterizedTest
  @ValueSource(strings = {"update_task", "create_comment"})
  @DisplayName("프로젝트가 없거나 삭제되면 UUID와 label을 통한 태스크 쓰기를 차단한다")
  void missingOrDeletedProjectBlocksTaskWritesByUuidAndLabel(String name) {
    seed();
    when(projects.listDetailsByWorkspaceId(workspaceId)).thenReturn(List.of());
    for (String reference : List.of("MOM-0993", taskId.toString(), UUID.randomUUID().toString())) {
      ObjectNode args = mapper.createObjectNode().put("task", reference);
      if (name.equals("create_comment")) {
        args.put("body", "Comment");
      }
      assertThat(call(name, args.toString()).path("isError").asBoolean()).isTrue();
    }
    verifyNoInteractions(taskWriter, updates, workspaces);
  }

  @Test
  @DisplayName("다른 프로젝트의 마일스톤 참조와 중복 이름을 거부한다")
  void rejectsMilestoneFromAnotherProjectAndAmbiguousNames() {
    seed();
    // 다른 project의 마일스톤은 조회 범위에 들어오지 않는다.
    when(milestones.listDetailsByProjectIds(List.of(projectId))).thenReturn(List.of());
    assertThat(
            call(
                    "create_task",
                    "{\"project\":\"Sprint\",\"title\":\"Task\",\"milestone\":\"Release\"}")
                .path("isError")
                .asBoolean())
        .isTrue();
    verify(milestones).listDetailsByProjectIds(List.of(projectId));
    when(milestones.listDetailsByProjectIds(List.of(projectId)))
        .thenReturn(
            List.of(
                milestone(milestoneId, projectId, "Release"),
                milestone(UUID.randomUUID(), projectId, "Release")));
    assertThat(call("delete_milestone", "{\"milestone\":\"Release\"}").path("isError").asBoolean())
        .isTrue();
    verifyNoInteractions(taskWriter, milestoneWriter);
  }

  @Test
  @DisplayName("태스크 소속을 확인하고 인증된 사용자를 작성자로 댓글을 생성한다")
  void createsCommentUsingAuthenticatedAuthorAndTaskOwnership() {
    seed();
    assertThat(text(call("create_comment", "{\"task\":\"mom-0993\",\"body\":\" Comment \"}")))
        .isEqualTo("Added a comment to MOM-0993.");
    verify(updates)
        .create(
            new CreateTaskUpdateCommand(
                taskId, workspaceId, projectId, userId, "Comment", TaskUpdateKind.COMMENT, null));
  }

  @Test
  @DisplayName("마일스톤 생성·수정·삭제 시 기존 텍스트 응답을 유지한다")
  void createsUpdatesAndDeletesMilestonesWithLegacyText() {
    seed();
    when(milestoneWriter.create(any())).thenReturn(milestone(milestoneId, projectId, "Release"));
    when(milestoneWriter.update(any())).thenReturn(milestone(milestoneId, projectId, "Release"));
    assertThat(
            text(
                call(
                    "create_milestone",
                    "{\"project\":\"Sprint\",\"name\":\" Release \",\"progress\":0}")))
        .isEqualTo(
            "Created milestone Release ("
                + milestoneId
                + ").\nproject: PRJ-0003 Sprint · status: active · target: 2026-10-01 · version: 0");
    ArgumentCaptor<CreateMilestoneCommand> create =
        ArgumentCaptor.forClass(CreateMilestoneCommand.class);
    verify(milestoneWriter).create(create.capture());
    assertThat(create.getValue().requesterId()).isEqualTo(userId);
    assertThat(create.getValue().ownerUserIds()).isEmpty();
    assertThat(create.getValue().progress()).isZero();
    assertThat(text(call("update_milestone", "{\"milestone\":\"Release\",\"progress\":40}")))
        .isEqualTo(
            "Updated milestone Release ("
                + milestoneId
                + ").\nstatus: active · health: on_track · progress: 40% · target: 2026-10-01 · version: 0");
    verify(milestoneWriter)
        .update(
            new UpdateMilestoneCommand(
                milestoneId, "", "", false, "", null, false, "", 40, "", false, null));
    assertThat(text(call("delete_milestone", "{\"milestone\":\"" + milestoneId + "\"}")))
        .isEqualTo("Removed milestone Release (" + milestoneId + ").");
    verify(milestoneWriter).delete(milestoneId, null);
  }

  @ParameterizedTest
  @DisplayName("마일스톤 수정에서 null이나 빈 문자열을 명시한 필드는 삭제한다")
  @ValueSource(strings = {"null", "\"\""})
  void explicitNullAndEmptyClearMilestoneFields(String value) {
    seed();
    when(milestoneWriter.update(any())).thenReturn(milestone(milestoneId, projectId, "Release"));
    assertThat(
            call(
                    "update_milestone",
                    "{\"milestone\":\"Release\",\"description\":"
                        + value
                        + ",\"summary\":"
                        + value
                        + ",\"target_date\":"
                        + value
                        + ",\"progress\":0}")
                .path("isError")
                .asBoolean())
        .isFalse();
    verify(milestoneWriter)
        .update(
            new UpdateMilestoneCommand(
                milestoneId, "", "", true, "", null, true, "", 0, "", true, null));
  }

  @ParameterizedTest
  @DisplayName("마일스톤 수정에서 타입이 잘못된 필드는 조회와 writer 호출 전에 거부한다")
  @ValueSource(
      strings = {
        "{\"description\":42}",
        "{\"summary\":false}",
        "{\"target_date\":[]}",
        "{\"name\":null}",
        "{\"status\":null}",
        "{\"health_status\":null}"
      })
  void rejectsInvalidMilestoneFieldTypes(String fields) {
    seed();
    String field = mapper.readTree(fields).properties().iterator().next().getKey();
    JsonNode result = call("update_milestone", "{\"milestone\":\"Release\"," + fields.substring(1));

    assertThat(result.path("isError").asBoolean()).isTrue();
    assertThat(text(result)).isEqualTo("Unknown argument or invalid argument type: " + field);
    verifyNoInteractions(projects, milestones, milestoneWriter);
  }

  @Test
  @DisplayName("마일스톤 수정에서 새 설명·요약·목표일 값을 writer에 전달한다")
  void mapsMilestoneReplacementValues() {
    seed();
    when(milestoneWriter.update(any())).thenReturn(milestone(milestoneId, projectId, "Release"));
    call(
        "update_milestone",
        """
        {"milestone":"Release","description":"new description","summary":"new summary",
         "target_date":"2026-11-01"}
        """);
    verify(milestoneWriter)
        .update(
            new UpdateMilestoneCommand(
                milestoneId,
                "",
                "new description",
                true,
                "",
                LocalDate.of(2026, 11, 1),
                true,
                "",
                null,
                "new summary",
                true,
                null));
  }

  @ParameterizedTest
  @ValueSource(strings = {"-1", "101", "1.5", "2147483648", "null", "\"10\""})
  @DisplayName("범위나 타입이 잘못된 마일스톤 진행률을 거부한다")
  void invalidProgressIsRejected(String value) {
    seed();
    assertThat(
            call("update_milestone", "{\"milestone\":\"Release\",\"progress\":" + value + "}")
                .path("isError")
                .asBoolean())
        .isTrue();
    verifyNoInteractions(milestoneWriter);
  }

  @Test
  @DisplayName("예상한 writer 오류는 상세를 숨겨 변환하고 내부 오류는 전파한다")
  void mapsExpectedWriterErrorsWithoutExposingDetailsAndPropagatesInternalErrors() {
    seed();
    when(taskWriter.patch(any()))
        .thenThrow(FieldValidationException.forField("assignee_id", "private detail"));
    assertThat(text(call("update_task", "{\"task\":\"MOM-0993\"}")))
        .isEqualTo("Invalid value or reference for this tool.");
    doThrow(new BusinessException(CommonErrorCode.COMMON_NOT_FOUND, "private detail"))
        .when(taskWriter)
        .patch(any());
    assertThat(text(call("update_task", "{\"task\":\"MOM-0993\"}")))
        .isEqualTo("Resource not found in this workspace.");
    doThrow(new OptimisticLockingFailureException("private SQL")).when(taskWriter).patch(any());
    assertThat(text(call("update_task", "{\"task\":\"MOM-0993\"}")))
        .contains("Conflict:")
        .doesNotContain("private");
    doThrow(new IllegalStateException("private SQL")).when(taskWriter).patch(any());
    assertThatThrownBy(() -> call("update_task", "{\"task\":\"MOM-0993\"}"))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("프로젝트를 만들면 요청자를 소유자로 두고 생략한 값은 기본값에 맡긴다")
  void createsProjectOwnedByRequester() {
    ProjectDetail project = seedAdmin();
    when(projectCreator.create(any())).thenReturn(project);

    assertThat(
            text(call("create_project", "{\"name\":\" Sprint \",\"health_status\":\"AT_RISK\"}")))
        .isEqualTo(
            "Created project PRJ-0003 Sprint ("
                + projectId
                + ").\nstatus: active · health: planned · target: none");
    verify(projectCreator)
        .create(
            new CreateProjectCommand(
                workspaceId,
                userId,
                "Sprint",
                "",
                null,
                ProjectHealthStatus.AT_RISK,
                null,
                "",
                null,
                null,
                null,
                List.of(),
                null));
  }

  @Test
  @DisplayName("프로젝트 수정에서 생략한 필드는 유지하고 전달한 값만 writer에 넘긴다")
  void mapsOmittedAndReplacedProjectFields() {
    ProjectDetail project = seedAdmin();
    when(projectWriter.update(any())).thenReturn(project);

    assertThat(text(call("update_project", "{\"project\":\"prj-0003\",\"status\":\"Archived\"}")))
        .isEqualTo(
            "Updated project PRJ-0003 Sprint ("
                + projectId
                + ").\nstatus: active · health: planned · target: none");
    verify(projectWriter)
        .update(
            new UpdateProjectCommand(
                projectId, "", "", false, "", false, null, false, ProjectStatus.ARCHIVED, null));

    call(
        "update_project",
        """
        {"project":"Sprint","name":"New","description":"new description","summary":"new summary",
         "target_date":"2027-01-31","health_status":"on_track"}
        """);
    verify(projectWriter)
        .update(
            new UpdateProjectCommand(
                projectId,
                "New",
                "new description",
                true,
                "new summary",
                true,
                LocalDate.of(2027, 1, 31),
                true,
                null,
                ProjectHealthStatus.ON_TRACK));
  }

  @ParameterizedTest
  @ValueSource(strings = {"null", "\"\""})
  @DisplayName("프로젝트 수정에서 null이나 빈 문자열을 명시한 필드는 삭제한다")
  void explicitNullAndEmptyClearProjectFields(String value) {
    ProjectDetail project = seedAdmin();
    when(projectWriter.update(any())).thenReturn(project);
    call(
        "update_project",
        "{\"project\":\"Sprint\",\"description\":"
            + value
            + ",\"summary\":"
            + value
            + ",\"target_date\":"
            + value
            + "}");
    verify(projectWriter)
        .update(
            new UpdateProjectCommand(projectId, "", "", true, "", true, null, true, null, null));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"status\":\"deleted\"}",
        "{\"health_status\":\"unknown\"}",
        "{\"target_date\":\"2026-02-30\"}",
        "{\"name\":null}",
        "{\"status\":null}",
        "{\"progress\":10}",
        "{\"owner\":\"me\"}",
        "{\"project\":\"absent\"}"
      })
  @DisplayName("잘못된 프로젝트 값이나 참조는 writer 호출 전에 거부한다")
  void invalidProjectValuesCannotReachWriter(String fields) {
    seedAdmin();
    ObjectNode args = mapper.createObjectNode().put("project", "Sprint");
    args.setAll((ObjectNode) mapper.readTree(fields));
    assertThat(call("update_project", args.toString()).path("isError").asBoolean()).isTrue();
    verifyNoInteractions(projectWriter);
  }

  @Test
  @DisplayName("admin보다 낮은 멤버의 프로젝트 쓰기는 프로젝트를 조회하기 전에 거부한다")
  void memberCannotWriteProjects() {
    for (JsonNode result :
        List.of(
            call("create_project", "{\"name\":\"New\"}"),
            call("update_project", "{\"project\":\"Sprint\",\"name\":\"New\"}"))) {
      assertThat(result.path("isError").asBoolean()).isTrue();
      assertThat(text(result))
          .isEqualTo("Only workspace admins and owners can create or update projects.");
    }
    verifyNoInteractions(projects, projectCreator, projectWriter);
  }

  @Test
  @DisplayName("참조를 해석한 뒤 삭제된 프로젝트의 수정은 내부 오류가 아닌 도구 오류로 반환한다")
  void projectDeletedAfterResolutionIsToolError() {
    seedAdmin();
    when(projectWriter.update(any()))
        .thenThrow(new BusinessException(ProjectErrorCode.PROJECT_NOT_FOUND));
    assertThat(text(call("update_project", "{\"project\":\"Sprint\",\"name\":\"New\"}")))
        .isEqualTo("Resource not found in this workspace.");
  }

  private ProjectDetail seedAdmin() {
    seed();
    when(memberships.roleOf(workspaceId, userId)).thenReturn(Optional.of(WorkspaceRole.ADMIN));
    return projects.listDetailsByWorkspaceId(workspaceId).getFirst();
  }

  private void seed() {
    when(projects.listDetailsByWorkspaceId(workspaceId))
        .thenReturn(
            List.of(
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
                    now)));
    when(tasks.findSnapshotByLabel(workspaceId, "MOM-0993")).thenReturn(Optional.of(task()));
    when(tasks.findSnapshotInWorkspace(workspaceId, taskId)).thenReturn(Optional.of(task()));
    when(milestones.listDetailsByProjectIds(List.of(projectId)))
        .thenReturn(List.of(milestone(milestoneId, projectId, "Release")));
    when(milestones.listByIds(List.of(projectId), List.of(milestoneId)))
        .thenReturn(List.of(milestone(milestoneId, projectId, "Release")));
    when(memberships.listMembershipDetails(workspaceId))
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
  }

  private TaskSnapshot task() {
    return new TaskSnapshot(
        taskId,
        workspaceId,
        projectId,
        milestoneId,
        "MOM-0993",
        "Write tools",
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
  }

  private MilestoneDetail milestone(UUID id, UUID project, String name) {
    return new MilestoneDetail(
        id,
        project,
        name,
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
        0L);
  }

  private McpGrantDetail grant(Set<String> scopes) {
    return new McpGrantDetail(
        context.grantId(), userId, "client", workspaceId, List.copyOf(scopes), now, null, now);
  }

  private McpAuthenticationContext withScopes(Set<String> scopes) {
    return new McpAuthenticationContext(context.grantId(), userId, "client", workspaceId, scopes);
  }

  private JsonNode call(String name, String args) {
    return service.call(name, mapper.readTree(args), context).orElseThrow();
  }

  private static String text(JsonNode result) {
    assertThat(result.path("resultType").asText()).isEqualTo("complete");
    return result.path("content").get(0).path("text").asText();
  }
}
