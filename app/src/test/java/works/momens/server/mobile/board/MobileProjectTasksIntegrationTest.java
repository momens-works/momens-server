package works.momens.server.mobile.board;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

/** 실제 토큰과 PostgreSQL로 보안 필터부터 보드 조합·라벨 발급까지 검증합니다. 조회 fixture는 생성 API와 독립적으로 SQL로 구성합니다. */
@SpringBootTest
@AutoConfigureMockMvc
class MobileProjectTasksIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenTestFactory accessTokens;
  @Autowired private UserService userService;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("보드는 다섯 상태 그룹을 in_progress·todo·done·cancelled·backlog 순서로 반환한다")
  void boardGroupsAllFiveStatusesInOrder() throws Exception {
    UserProfile cheolsu = userService.findOrCreate("tasks-it-board@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("tasks-board");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "tasks-board-project");

    insertTask(workspace, project, "백로그", "backlog", "medium", "pm");
    insertTask(workspace, project, "긴급 투두", "todo", "urgent", "frontend");
    insertTask(workspace, project, "진행중", "in_progress", "medium", "pm");
    insertTask(workspace, project, "완료", "done", "low", "pm");
    insertTask(workspace, project, "취소", "cancelled", "high", "pm");

    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/tasks", project)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(cheolsu.id()))
                .header("API-Version", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("프로젝트 태스크"))
        .andExpect(jsonPath("$.description").value(""))
        .andExpect(jsonPath("$.groups.length()").value(5))
        .andExpect(jsonPath("$.groups[0].group_key").value("in_progress"))
        .andExpect(jsonPath("$.groups[0].label").value("진행 중"))
        .andExpect(jsonPath("$.groups[0].count").value(1))
        .andExpect(jsonPath("$.groups[1].group_key").value("todo"))
        .andExpect(jsonPath("$.groups[1].label").value("할 일"))
        .andExpect(jsonPath("$.groups[1].count").value(1))
        .andExpect(jsonPath("$.groups[1].tasks[0].title").value("긴급 투두"))
        // 저장된 urgent를 변환 없이 반환합니다.
        .andExpect(jsonPath("$.groups[1].tasks[0].priority").value("urgent"))
        .andExpect(jsonPath("$.groups[1].tasks[0].material_count").value(0))
        .andExpect(jsonPath("$.groups[2].group_key").value("done"))
        .andExpect(jsonPath("$.groups[2].label").value("완료"))
        .andExpect(jsonPath("$.groups[2].count").value(1))
        .andExpect(jsonPath("$.groups[3].group_key").value("cancelled"))
        .andExpect(jsonPath("$.groups[3].label").value("취소"))
        .andExpect(jsonPath("$.groups[3].count").value(1))
        .andExpect(jsonPath("$.groups[4].group_key").value("backlog"))
        .andExpect(jsonPath("$.groups[4].label").value("백로그"))
        .andExpect(jsonPath("$.groups[4].count").value(1))
        .andExpect(jsonPath("$.groups[4].tasks[0].title").value("백로그"));
  }

  @Test
  @DisplayName("보드는 모든 필터에 맞는 태스크만 전체 roles와 함께 반환하고 unassigned 필터도 적용한다")
  void boardReturnsOnlyTasksMatchingFiltersWithFullRoles() throws Exception {
    UserProfile cheolsu = userService.findOrCreate("tasks-it-filter@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("tasks-filter");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "tasks-filter-project");
    LocalDate dueDate = LocalDate.of(2026, 10, 27);

    UUID matching = insertTask(workspace, project, "matching", "todo", "high", "design");
    jdbcTemplate.update("INSERT INTO task_roles (task_id, role) VALUES (?, 'pm')", matching);
    assign(matching, cheolsu.id(), dueDate);
    assign(insertTask(workspace, project, "low", "todo", "low", "design"), cheolsu.id(), dueDate);
    assign(
        insertTask(workspace, project, "unassigned", "in_progress", "urgent", "design"),
        null,
        dueDate);
    UserProfile other =
        userService.findOrCreate("tasks-it-filter-other@momens.works", "Other", null);
    assign(
        insertTask(workspace, project, "other-role", "todo", "high", "backend"),
        cheolsu.id(),
        dueDate);
    assign(
        insertTask(workspace, project, "other-due-date", "todo", "high", "design"),
        cheolsu.id(),
        dueDate.plusDays(1));
    assign(
        insertTask(workspace, project, "other-assignee", "todo", "high", "design"),
        other.id(),
        dueDate);
    String token = "Bearer " + accessTokens.issueAccessToken(cheolsu.id());

    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/tasks", project)
                .header("Authorization", token)
                .header("API-Version", "1")
                .param("roles", "design")
                .param("priorities", "high", "urgent")
                .param("due_date_from", "2026-10-27")
                .param("due_date_to", "2026-10-27")
                .param("assignee_ids", cheolsu.id().toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.groups.length()").value(5))
        .andExpect(jsonPath("$.groups[0].count").value(0))
        .andExpect(jsonPath("$.groups[1].count").value(1))
        .andExpect(jsonPath("$.groups[1].tasks[0].title").value("matching"))
        .andExpect(jsonPath("$.groups[1].tasks[0].roles", contains("pm", "design")));

    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/tasks", project)
                .header("Authorization", token)
                .header("API-Version", "1")
                .param("unassigned", "true"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.groups[0].count").value(1))
        .andExpect(jsonPath("$.groups[0].tasks[0].title").value("unassigned"))
        .andExpect(jsonPath("$.groups[1].count").value(0));
  }

  @Test
  @DisplayName("마감일 미지정 필터와 담당자 필터를 함께 적용하면 두 필터를 모두 충족하는 태스크만 반환한다")
  void boardReturnsOnlyTasksWithoutDueDateForSelectedAssignee() throws Exception {
    UserProfile cheolsu =
        userService.findOrCreate("tasks-it-no-due-date@momens.works", "김철수", null);
    UserProfile other =
        userService.findOrCreate("tasks-it-no-due-date-other@momens.works", "Other", null);
    UUID workspace = insertWorkspace("tasks-no-due-date");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "tasks-no-due-date-project");
    assign(
        insertTask(workspace, project, "no-due-date", "todo", "high", "design"),
        cheolsu.id(),
        null);
    assign(
        insertTask(workspace, project, "with-due-date", "todo", "high", "design"),
        cheolsu.id(),
        LocalDate.of(2026, 10, 27));
    assign(
        insertTask(workspace, project, "other-assignee", "todo", "high", "design"),
        other.id(),
        null);
    String token = "Bearer " + accessTokens.issueAccessToken(cheolsu.id());

    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/tasks", project)
                .header("Authorization", token)
                .header("API-Version", "1")
                .param("due_date_unassigned", "true")
                .param("assignee_ids", cheolsu.id().toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.groups[1].count").value(1))
        .andExpect(jsonPath("$.groups[1].tasks[0].title").value("no-due-date"));
  }

  @Test
  @DisplayName("due_date_from이 due_date_to보다 늦으면 COMMON_VALIDATION_FAILED와 due_date_from 필드를 응답한다")
  void boardRejectsDueDateFromAfterDueDateTo() throws Exception {
    UserProfile cheolsu = userService.findOrCreate("tasks-it-due-range@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("tasks-due-range");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "tasks-due-range-project");

    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/tasks", project)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(cheolsu.id()))
                .header("API-Version", "1")
                .param("due_date_from", "2026-10-28")
                .param("due_date_to", "2026-10-27"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("due_date_from"));
  }

  @Test
  @DisplayName("태스크를 생성하면 todo 상태와 MOM- 라벨로 저장하고 응답한다")
  void createTaskPersistsTodoTaskWithMomLabel() throws Exception {
    UserProfile cheolsu = userService.findOrCreate("tasks-it-create@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("tasks-create");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "tasks-create-project");

    mockMvc
        .perform(
            post("/api/mobile/projects/{projectId}/tasks", project)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(cheolsu.id()))
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"권한 요청 점검\",\"roles\":[\"backend\"],\"priority\":\"high\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.task.project_id").value(project.toString()))
        .andExpect(jsonPath("$.task.title").value("권한 요청 점검"))
        .andExpect(jsonPath("$.task.status").value("todo"))
        .andExpect(jsonPath("$.task.priority").value("high"))
        .andExpect(jsonPath("$.task.roles", contains("backend")));

    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "SELECT status, priority, (SELECT role FROM task_roles WHERE task_id = tasks.id) AS role, label, workspace_id FROM tasks WHERE project_id = ?",
            project);
    assertThat(row.get("status")).isEqualTo("todo");
    assertThat(row.get("priority")).isEqualTo("high");
    assertThat(row.get("role")).isEqualTo("backend");
    assertThat((String) row.get("label")).startsWith("MOM-");
    assertThat(row.get("workspace_id")).isEqualTo(workspace);
  }

  @Test
  @DisplayName("roles 두 개로 생성하면 생성·상세·보드 응답이 두 역할을 같은 순서로 반환한다")
  void createWithTwoRolesReturnsBothRolesFromCreateDetailAndBoard() throws Exception {
    UserProfile user = userService.findOrCreate("tasks-it-roles@momens.works", "user", null);
    UUID workspace = insertWorkspace("tasks-roles");
    addMember(workspace, user.id(), "owner");
    UUID project = insertProject(workspace, user.id(), "tasks-roles-project");
    String token = "Bearer " + accessTokens.issueAccessToken(user.id());

    String created =
        mockMvc
            .perform(
                post("/api/mobile/projects/{projectId}/tasks", project)
                    .header("Authorization", token)
                    .header("API-Version", "1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"title\":\"Roles\",\"roles\":[\"backend\",\"pm\"],\"priority\":\"high\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.task.roles", contains("pm", "backend")))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String taskId = JsonPath.read(created, "$.task.id");

    mockMvc
        .perform(
            get("/api/mobile/tasks/{taskId}", taskId)
                .header("Authorization", token)
                .header("API-Version", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", contains("pm", "backend")));
    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/tasks", project)
                .header("Authorization", token)
                .header("API-Version", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.groups[1].tasks[0].roles", contains("pm", "backend")));
  }

  @ParameterizedTest
  @DisplayName("roles가 없거나 비었거나 중복되면 COMMON_VALIDATION_FAILED와 roles 필드를 응답한다")
  @ValueSource(
      strings = {
        "{\"title\":\"Roles\",\"priority\":\"high\"}",
        "{\"title\":\"Roles\",\"roles\":[],\"priority\":\"high\"}",
        "{\"title\":\"Roles\",\"roles\":[\"pm\",\"pm\"],\"priority\":\"high\"}",
        "{\"title\":\"Roles\",\"role\":\"pm\",\"priority\":\"high\"}"
      })
  void createRejectsMissingEmptyOrDuplicateRoles(String body) throws Exception {
    UserProfile user =
        userService.findOrCreate("tasks-it-invalid-roles@momens.works", "user", null);
    UUID workspace = insertWorkspace("tasks-invalid-roles-" + UUID.randomUUID());
    addMember(workspace, user.id(), "owner");
    UUID project = insertProject(workspace, user.id(), "tasks-invalid-roles-project");

    mockMvc
        .perform(
            post("/api/mobile/projects/{projectId}/tasks", project)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(user.id()))
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("roles"));
  }

  @ParameterizedTest
  @DisplayName("태스크 수정 요청에 필수 역할 정보가 누락되면 해당 필드의 유효성 검증 오류를 반환한다")
  @ValueSource(
      strings = {
        "{\"title\":\"Roles\",\"priority\":\"high\",\"status\":\"todo\"}",
        "{\"title\":\"Roles\",\"role\":\"pm\",\"priority\":\"high\",\"status\":\"todo\"}"
      })
  void updateRejectsMissingRoles(String body) throws Exception {
    UserProfile user =
        userService.findOrCreate("tasks-it-update-missing-roles@momens.works", "user", null);
    UUID workspace = insertWorkspace("tasks-update-missing-roles-" + UUID.randomUUID());
    addMember(workspace, user.id(), "owner");
    UUID project = insertProject(workspace, user.id(), "tasks-update-missing-roles-project");
    UUID task = insertTask(workspace, project, "Roles", "todo", "high", "pm");

    mockMvc
        .perform(
            patch("/api/mobile/tasks/{taskId}", task)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(user.id()))
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("roles"));
  }

  @Test
  @DisplayName("제목이 공백이면 COMMON_VALIDATION_FAILED로 응답한다")
  void createTaskRejectsBlankTitleWithStandardError() throws Exception {
    UserProfile cheolsu = userService.findOrCreate("tasks-it-validation@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("tasks-validation");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "tasks-validation-project");

    mockMvc
        .perform(
            post("/api/mobile/projects/{projectId}/tasks", project)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(cheolsu.id()))
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"  \",\"roles\":[\"pm\"],\"priority\":\"medium\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
  }

  @Test
  @DisplayName("수정 요청의 체크리스트 id가 중복되면 COMMON_VALIDATION_FAILED와 checklist_items 필드를 응답한다")
  void updateRejectsDuplicateChecklistIdsWithRequestField() throws Exception {
    UserProfile user =
        userService.findOrCreate("tasks-duplicate-checklist@momens.works", "사용자", null);
    UUID workspace = insertWorkspace("tasks-duplicate-checklist");
    addMember(workspace, user.id(), "owner");
    UUID project = insertProject(workspace, user.id(), "tasks-duplicate-checklist");
    UUID task = insertTask(workspace, project, "작업", "todo", "medium", "pm");
    UUID item = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO task_checklist_items(id, task_id, title, completed, position) VALUES (?, ?, '기준', false, 0)",
        item,
        task);
    String body =
        """
        {"title":"작업","roles":["pm"],"priority":"medium","status":"todo",
         "checklist_items":[{"id":"%s","title":"기준"},{"id":"%s","title":"중복"}]}
        """
            .formatted(item, item);

    mockMvc
        .perform(
            patch("/api/mobile/tasks/{taskId}", task)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(user.id()))
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("checklist_items"));
  }

  @Test
  @DisplayName("생성 시 due_date를 저장하고 수정 요청의 due_date가 null이면 지운다")
  void createStoresDueDateAndUpdateWithNullClearsIt() throws Exception {
    UserProfile cheolsu = userService.findOrCreate("tasks-it-due-date@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("tasks-due-date");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "tasks-due-date-project");
    String authorization = "Bearer " + accessTokens.issueAccessToken(cheolsu.id());

    mockMvc
        .perform(
            post("/api/mobile/projects/{projectId}/tasks", project)
                .header("Authorization", authorization)
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"title\":\"권한 요청 점검\",\"roles\":[\"backend\"],\"priority\":\"high\","
                        + "\"due_date\":\"2026-09-25\"}"))
        .andExpect(status().isCreated());
    UUID task =
        jdbcTemplate.queryForObject(
            "SELECT id FROM tasks WHERE project_id = ?", UUID.class, project);
    assertThat(dueDateOf(task)).isEqualTo(LocalDate.of(2026, 9, 25));

    mockMvc
        .perform(
            patch("/api/mobile/tasks/{taskId}", task)
                .header("Authorization", authorization)
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"title\":\"권한 요청 점검\",\"roles\":[\"backend\"],\"priority\":\"high\","
                        + "\"status\":\"todo\",\"due_date\":null}"))
        .andExpect(status().isNoContent());
    assertThat(dueDateOf(task)).isNull();
  }

  @Test
  @DisplayName("수정 요청에 due_date가 없으면 기존 due_date를 유지한다")
  void updateWithoutDueDateKeepsIt() throws Exception {
    UserProfile cheolsu =
        userService.findOrCreate("tasks-it-keep-due-date@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("tasks-keep-due-date");
    addMember(workspace, cheolsu.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "tasks-keep-due-date-project");
    UUID task = insertTask(workspace, project, "before-edit", "todo", "high", "backend");
    LocalDate dueDate = LocalDate.of(2026, 9, 25);
    assign(task, null, dueDate);

    mockMvc
        .perform(
            patch("/api/mobile/tasks/{taskId}", task)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(cheolsu.id()))
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"title\":\"after-edit\",\"roles\":[\"design\",\"pm\"],\"assignee_id\":null,"
                        + "\"priority\":\"high\",\"status\":\"todo\",\"purpose\":\"\","
                        + "\"checklist_items\":[]}"))
        .andExpect(status().isNoContent());

    assertThat(
            jdbcTemplate.queryForObject("SELECT title FROM tasks WHERE id = ?", String.class, task))
        .isEqualTo("after-edit");
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT role FROM task_roles WHERE task_id = ?", String.class, task))
        .containsExactlyInAnyOrder("design", "pm");
    assertThat(dueDateOf(task)).isEqualTo(dueDate);
  }

  @Test
  @DisplayName("워크스페이스 멤버가 아니면 403 AUTH_FORBIDDEN으로 응답한다")
  void returnsForbiddenWhenCallerIsNotWorkspaceMember() throws Exception {
    UserProfile gildong = userService.findOrCreate("tasks-it-owner@momens.works", "홍길동", null);
    UserProfile cheolsu = userService.findOrCreate("tasks-it-stranger@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("tasks-forbidden");
    addMember(workspace, gildong.id(), "owner");
    UUID project = insertProject(workspace, gildong.id(), "tasks-forbidden-project");

    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/tasks", project)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(cheolsu.id()))
                .header("API-Version", "1"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("AUTH_FORBIDDEN"));
  }

  @Test
  @DisplayName("없는 프로젝트는 404 PROJECT_NOT_FOUND로 응답한다")
  void returnsNotFoundForUnknownProject() throws Exception {
    UserProfile caller = userService.findOrCreate("tasks-it-404@momens.works", "김철수", null);

    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/tasks", UUID.randomUUID())
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(caller.id()))
                .header("API-Version", "1"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("PROJECT_NOT_FOUND"));
  }

  @Test
  @DisplayName("토큰이 없으면 401 AUTH_UNAUTHORIZED로 응답한다")
  void returnsStandardUnauthorizedWithoutToken() throws Exception {
    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/tasks", UUID.randomUUID())
                .header("API-Version", "1"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_UNAUTHORIZED"));
  }

  private UUID insertWorkspace(String slug) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, ?, ?)", id, "모멘스", slug);
    return id;
  }

  private LocalDate dueDateOf(UUID taskId) {
    return jdbcTemplate.queryForObject(
        "SELECT due_date FROM tasks WHERE id = ?", LocalDate.class, taskId);
  }

  private void assign(UUID taskId, UUID assigneeId, LocalDate dueDate) {
    jdbcTemplate.update(
        "UPDATE tasks SET assignee_id = ?, due_date = ? WHERE id = ?", assigneeId, dueDate, taskId);
  }

  private void addMember(UUID workspaceId, UUID userId, String role) {
    jdbcTemplate.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, ?)",
        workspaceId,
        userId,
        role);
  }

  private UUID insertProject(UUID workspaceId, UUID ownerId, String name) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO projects (id, workspace_id, name, owner_id) VALUES (?, ?, ?, ?)",
        id,
        workspaceId,
        name,
        ownerId);
    return id;
  }

  private UUID insertTask(
      UUID workspaceId, UUID projectId, String title, String status, String priority, String role) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO tasks (id, workspace_id, project_id, title, status, priority)"
            + " VALUES (?, ?, ?, ?, ?, ?)",
        id,
        workspaceId,
        projectId,
        title,
        status,
        priority);
    if (role != null) {
      jdbcTemplate.update("INSERT INTO task_roles (task_id, role) VALUES (?, ?)", id, role);
    }
    return id;
  }
}
