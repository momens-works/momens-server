package works.momens.server.web.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

@SpringBootTest
@AutoConfigureMockMvc
class WebTaskReadIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenTestFactory accessTokens;
  @Autowired private UserService userService;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName(
      "웹 태스크 수정 시 제목이 빈 문자열이면 기존 값을 유지하고, canonical하지 않은 status와 kind는 COMMON_VALIDATION_FAILED로 거부한다")
  void keepsTitleOnEmptyStringAndRejectsNonCanonicalValues() throws Exception {
    UserProfile caller = userService.findOrCreate("web-task-write@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID taskId = insertTask(workspaceId, projectId);
    addMember(workspaceId, caller.id());

    mockMvc
        .perform(
            authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("태스크"));

    mockMvc
        .perform(
            authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"progress\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("status"));

    mockMvc
        .perform(
            authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roles\":null}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("roles"));

    mockMvc
        .perform(
            authorized(post("/api/tasks/{taskId}/updates", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\" 내용 \",\"kind\":\"Comment\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("kind"));
  }

  @Test
  @DisplayName("웹에서 role을 지정해 생성한 태스크는 웹과 모바일 조회에서 동일한 role 목록을 반환하고, role 없이 생성한 태스크는 빈 목록을 반환한다")
  void createsTasksWithAndWithoutRolesReadableFromWebAndMobile() throws Exception {
    UserProfile caller = userService.findOrCreate("web-task-roles@momens.works", "user", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    addMember(workspaceId, caller.id());

    String created =
        mockMvc
            .perform(
                authorized(post("/api/projects/{projectId}/tasks", projectId), caller.id())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Roles\",\"roles\":[\"backend\",\"pm\"]}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.roles", contains("pm", "backend")))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String taskId = JsonPath.read(created, "$.id");
    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", contains("pm", "backend")));
    mockMvc
        .perform(authorized(get("/api/mobile/tasks/{taskId}", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", contains("pm", "backend")));

    String withoutRoles =
        mockMvc
            .perform(
                authorized(post("/api/projects/{projectId}/tasks", projectId), caller.id())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"No roles\"}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    mockMvc
        .perform(
            authorized(
                get("/api/tasks/{taskId}", (String) JsonPath.read(withoutRoles, "$.id")),
                caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles").isEmpty());
  }

  @Test
  @DisplayName("웹에서 만든 태스크는 생성·상세·목록·snapshot 응답에 만든 사람을 담고, 만든 사람 기록이 없는 태스크는 creator_id를 생략한다")
  void exposesCreatorAndOmitsItWhenNotRecorded() throws Exception {
    UserProfile caller = userService.findOrCreate("web-task-creator@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID legacyTaskId = insertTask(workspaceId, projectId, "MOM-104");
    addMember(workspaceId, caller.id());
    String creatorId = caller.id().toString();

    String created =
        mockMvc
            .perform(
                authorized(post("/api/projects/{projectId}/tasks", projectId), caller.id())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"만든 사람\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.creator_id").value(creatorId))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String taskId = JsonPath.read(created, "$.id");

    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.creator_id").value(creatorId));
    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}", legacyTaskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.creator_id").doesNotHaveJsonPath());
    mockMvc
        .perform(authorized(get("/api/projects/{projectId}/tasks", projectId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tasks[?(@.id == '%s')].creator_id", taskId).value(creatorId));
    mockMvc
        .perform(
            authorized(get("/api/workspaces/{workspaceId}/snapshot", workspaceId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tasks[?(@.id == '%s')].creator_id", taskId).value(creatorId))
        .andExpect(
            jsonPath("$.tasks[?(@.id == '%s')].id", legacyTaskId.toString())
                .value(legacyTaskId.toString()))
        .andExpect(
            jsonPath("$.tasks[?(@.id == '%s')].creator_id", legacyTaskId.toString()).isEmpty());
  }

  @Test
  @DisplayName("웹에서 role만 수정해도 version과 updated_at이 갱신되며, 변경된 role 목록이 모바일 상세 조회에 반영된다")
  void patchingOnlyRolesIncrementsVersionAndIsReadableFromMobile() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-task-roles-patch@momens.works", "user", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID taskId = insertTask(workspaceId, projectId);
    jdbcTemplate.update("INSERT INTO task_roles (task_id, role) VALUES (?, 'backend')", taskId);
    addMember(workspaceId, caller.id());
    Timestamp updatedAtBefore = seedPreviousUpdate(taskId);

    mockMvc
        .perform(
            authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roles\":[\"design\",\"pm\"],\"version\":0}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", contains("pm", "design")))
        .andExpect(jsonPath("$.version").value(1));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT updated_at FROM tasks WHERE id = ?", Timestamp.class, taskId))
        .isAfter(updatedAtBefore);
    mockMvc
        .perform(authorized(get("/api/mobile/tasks/{taskId}", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", contains("pm", "design")));
  }

  @Test
  @DisplayName("웹에서 협업자 목록을 보내면 그 목록으로 교체되어 상세와 snapshot에 나오고, 빈 배열을 보내면 모두 제거된다")
  void replacesCollaboratorsAndServesThemOnDetailAndSnapshot() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-task-collaborator@momens.works", "홍길동", null);
    UserProfile teammate =
        userService.findOrCreate("web-task-collaborator-mate@momens.works", "김철수", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID taskId = insertTask(workspaceId, projectId);
    addMember(workspaceId, caller.id());
    addMember(workspaceId, teammate.id());
    jdbcTemplate.update("UPDATE tasks SET assignee_id = ? WHERE id = ?", caller.id(), taskId);
    Timestamp updatedAtBefore = seedPreviousUpdate(taskId);
    String[] both =
        Stream.of(caller.id(), teammate.id()).map(UUID::toString).sorted().toArray(String[]::new);

    mockMvc
        .perform(
            authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"collaborator_ids\":[\"%s\",\"%s\"],\"version\":0}"
                        .formatted(teammate.id(), caller.id())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.collaborator_ids", contains(both)))
        .andExpect(jsonPath("$.assignee_id").value(caller.id().toString()))
        .andExpect(jsonPath("$.version").value(1));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT updated_at FROM tasks WHERE id = ?", Timestamp.class, taskId))
        .isAfter(updatedAtBefore);
    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.collaborator_ids", contains(both)));
    mockMvc
        .perform(
            authorized(get("/api/workspaces/{workspaceId}/snapshot", workspaceId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tasks[0].collaborator_ids", contains(both)));

    mockMvc
        .perform(
            authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"collaborator_ids\":[\"%s\"]}".formatted(teammate.id())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.collaborator_ids", contains(teammate.id().toString())));
    mockMvc
        .perform(
            authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"collaborator_ids\":[]}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.collaborator_ids").isEmpty());
    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.collaborator_ids").isEmpty());
  }

  @Test
  @DisplayName(
      "다른 워크스페이스 사용자를 협업자로 추가하거나 협업자 목록에 null, null 원소, 중복된 사용자를 보내면 COMMON_VALIDATION_FAILED로 거부한다")
  void rejectsOutsiderAndNullCollaborators() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-task-collaborator-reject@momens.works", "홍길동", null);
    UserProfile outsider =
        userService.findOrCreate("web-task-collaborator-outsider@momens.works", "김철수", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID taskId = insertTask(workspaceId, projectId);
    addMember(workspaceId, caller.id());
    addMember(insertWorkspace(), outsider.id());

    mockMvc
        .perform(
            authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"collaborator_ids\":[\"%s\"]}".formatted(outsider.id())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("collaborator_ids"));
    for (String collaborators :
        new String[] {"null", "[null]", "[\"%s\",\"%s\"]".formatted(caller.id(), caller.id())}) {
      mockMvc
          .perform(
              authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"collaborator_ids\":" + collaborators + "}"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
          .andExpect(jsonPath("$.error.details.fields[0].field", startsWith("collaborator_ids")));
    }
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM task_collaborators WHERE task_id = ?", Long.class, taskId))
        .isZero();
  }

  @Test
  @DisplayName("워크스페이스를 떠난 협업자는 남아 있고, 같은 목록을 다시 보내도 거부하지 않는다")
  void keepsCollaboratorWhoLeftWorkspace() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-task-collaborator-left@momens.works", "홍길동", null);
    UserProfile leaver =
        userService.findOrCreate("web-task-collaborator-leaver@momens.works", "김철수", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID taskId = insertTask(workspaceId, projectId);
    addMember(workspaceId, caller.id());
    addMember(workspaceId, leaver.id());
    mockMvc
        .perform(
            authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"collaborator_ids\":[\"%s\"]}".formatted(leaver.id())))
        .andExpect(status().isOk());
    jdbcTemplate.update(
        "DELETE FROM workspace_members WHERE workspace_id = ? AND user_id = ?",
        workspaceId,
        leaver.id());

    mockMvc
        .perform(
            authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"title\":\"제목 변경\",\"collaborator_ids\":[\"%s\"]}".formatted(leaver.id())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("제목 변경"))
        .andExpect(jsonPath("$.collaborator_ids", contains(leaver.id().toString())));
  }

  @Test
  @DisplayName("워크스페이스 멤버는 태스크·목록·업데이트·컨텍스트를 조회한다")
  void servesTaskUpdatesAndContextForWorkspaceMember() throws Exception {
    UserProfile caller = userService.findOrCreate("web-task-read@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID taskId = insertTask(workspaceId, projectId);
    UUID memoryId = UUID.randomUUID();
    UUID sourceRefId = UUID.randomUUID();
    addMember(workspaceId, caller.id());
    jdbcTemplate.update(
        "INSERT INTO task_updates (id, workspace_id, project_id, task_id, body, kind) VALUES (?, ?, ?, ?, ?, 'comment')",
        UUID.randomUUID(),
        workspaceId,
        projectId,
        taskId,
        "첫 업데이트");
    jdbcTemplate.update(
        "INSERT INTO confirmed_memories (id, workspace_id, memory_type, title) VALUES (?, ?, 'DECISION', '결정')",
        memoryId,
        workspaceId);
    jdbcTemplate.update(
        "INSERT INTO source_refs (id, workspace_id, source_type, source_object_type, source_object_id, title) VALUES (?, ?, 'NOTION', 'PAGE', 'page-1', '근거')",
        sourceRefId,
        workspaceId);
    link(workspaceId, taskId, "MEMORY", memoryId);
    link(workspaceId, taskId, "SOURCE_OBJECT", sourceRefId);

    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(taskId.toString()))
        .andExpect(jsonPath("$.label").value("MOM-100"));
    mockMvc
        .perform(authorized(get("/api/projects/{projectId}/tasks", projectId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tasks[0].id").value(taskId.toString()));
    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}/updates", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.updates[0].body").value("첫 업데이트"));
    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}/context", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.task_id").value(taskId.toString()))
        .andExpect(jsonPath("$.memories[0].id").value(memoryId.toString()))
        .andExpect(jsonPath("$.source_refs[0].id").value(sourceRefId.toString()));
  }

  @Test
  @DisplayName("Signal로 만든 태스크는 상세·목록·수정·snapshot 응답에 만든 방식과 그 Signal의 종류·제목을 담는다")
  void exposesOriginSignalOnEveryTaskResponse() throws Exception {
    UserProfile caller = userService.findOrCreate("web-task-origin@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    addMember(workspaceId, caller.id());
    String signalId = insertSignal(workspaceId, projectId, "앱 심사 제출 담당 논의").toString();
    String taskId =
        insertSignalTask(workspaceId, projectId, "MOM-106", UUID.fromString(signalId)).toString();

    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.origin_type").value("signal"))
        .andExpect(jsonPath("$.origin_signal.id").value(signalId))
        .andExpect(jsonPath("$.origin_signal.type").value("decision"))
        .andExpect(jsonPath("$.origin_signal.title").value("앱 심사 제출 담당 논의"));
    mockMvc
        .perform(authorized(get("/api/projects/{projectId}/tasks", projectId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tasks[0].origin_type").value("signal"))
        .andExpect(jsonPath("$.tasks[0].origin_signal.id").value(signalId))
        .andExpect(jsonPath("$.tasks[0].origin_signal.type").value("decision"))
        .andExpect(jsonPath("$.tasks[0].origin_signal.title").value("앱 심사 제출 담당 논의"));
    mockMvc
        .perform(
            authorized(get("/api/workspaces/{workspaceId}/snapshot", workspaceId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tasks[0].origin_type").value("signal"))
        .andExpect(jsonPath("$.tasks[0].origin_signal.id").value(signalId))
        .andExpect(jsonPath("$.tasks[0].origin_signal.type").value("decision"))
        .andExpect(jsonPath("$.tasks[0].origin_signal.title").value("앱 심사 제출 담당 논의"));
    mockMvc
        .perform(
            authorized(patch("/api/tasks/{taskId}", taskId), caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"제목 수정\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.origin_type").value("signal"))
        .andExpect(jsonPath("$.origin_signal.id").value(signalId));
  }

  @Test
  @DisplayName("웹에서 만든 태스크는 manual로 응답하고, 직접 만든 태스크와 Signal이 삭제된 태스크는 origin_signal을 생략한다")
  void omitsOriginSignalForManualTaskAndDeletedSignal() throws Exception {
    UserProfile caller = userService.findOrCreate("web-task-origin-omit@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    addMember(workspaceId, caller.id());
    UUID deletedSignalId = insertSignal(workspaceId, projectId, "삭제된 Signal");
    jdbcTemplate.update(
        "UPDATE signals SET deleted_at = ? WHERE id = ?",
        Timestamp.from(Instant.now()),
        deletedSignalId);
    UUID deletedSignalTaskId = insertSignalTask(workspaceId, projectId, "MOM-107", deletedSignalId);

    String created =
        mockMvc
            .perform(
                authorized(post("/api/projects/{projectId}/tasks", projectId), caller.id())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"직접 만든 작업\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.origin_type").value("manual"))
            .andExpect(jsonPath("$.origin_signal").doesNotExist())
            .andReturn()
            .getResponse()
            .getContentAsString();
    mockMvc
        .perform(
            authorized(
                get("/api/tasks/{taskId}", (String) JsonPath.read(created, "$.id")), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.origin_type").value("manual"))
        .andExpect(jsonPath("$.origin_signal").doesNotExist());
    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}", deletedSignalTaskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.origin_type").value("signal"))
        .andExpect(jsonPath("$.origin_signal").doesNotExist());
  }

  @Test
  @DisplayName("없는 태스크는 멤버십 확인보다 먼저 TASK_NOT_FOUND를 응답한다")
  void returnsTaskNotFoundBeforeMembershipCheck() throws Exception {
    UserProfile caller = userService.findOrCreate("web-task-404@momens.works", "홍길동", null);

    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}", UUID.randomUUID()), caller.id()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("TASK_NOT_FOUND"));
  }

  @Test
  @DisplayName("프로젝트가 소프트 삭제되면 태스크 상세·업데이트·컨텍스트는 TASK_NOT_FOUND를 응답한다")
  void hidesTasksWhoseProjectIsSoftDeleted() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-task-project-deleted@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID taskId = insertTask(workspaceId, projectId);
    addMember(workspaceId, caller.id());
    jdbcTemplate.update(
        "UPDATE projects SET deleted_at = ? WHERE id = ?",
        Timestamp.from(Instant.now()),
        projectId);

    for (String path :
        new String[] {
          "/api/tasks/{taskId}", "/api/tasks/{taskId}/updates", "/api/tasks/{taskId}/context"
        }) {
      mockMvc
          .perform(authorized(get(path, taskId), caller.id()))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.error.code").value("TASK_NOT_FOUND"));
    }
  }

  @Test
  @DisplayName("워크스페이스 멤버가 아니면 태스크 조회는 AUTH_FORBIDDEN을 응답한다")
  void rejectsTaskReadForNonMember() throws Exception {
    UserProfile caller = userService.findOrCreate("web-task-forbidden@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID taskId = insertTask(workspaceId, projectId);

    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}", taskId), caller.id()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("AUTH_FORBIDDEN"))
        .andExpect(jsonPath("$.error.details.workspace_id").value(workspaceId.toString()))
        .andExpect(jsonPath("$.error.details.required_role").value("member"));
  }

  @Test
  @DisplayName("태스크 목록은 소프트 삭제를 제외하고 생성 시각 내림차순으로 응답한다")
  void listsLiveTasksInCreatedAtDescendingOrder() throws Exception {
    UserProfile caller = userService.findOrCreate("web-task-list-order@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID olderTaskId = insertTask(workspaceId, projectId, "MOM-101");
    UUID newerTaskId = insertTask(workspaceId, projectId, "MOM-102");
    UUID deletedTaskId = insertTask(workspaceId, projectId, "MOM-103");
    addMember(workspaceId, caller.id());
    jdbcTemplate.update(
        "UPDATE tasks SET created_at = ? WHERE id = ?",
        Timestamp.from(Instant.parse("2026-08-20T00:00:00Z")),
        olderTaskId);
    jdbcTemplate.update(
        "UPDATE tasks SET created_at = ? WHERE id = ?",
        Timestamp.from(Instant.parse("2026-08-21T00:00:00Z")),
        newerTaskId);
    jdbcTemplate.update(
        "UPDATE tasks SET deleted_at = ? WHERE id = ?",
        Timestamp.from(Instant.now()),
        deletedTaskId);

    mockMvc
        .perform(authorized(get("/api/projects/{projectId}/tasks", projectId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tasks.length()").value(2))
        .andExpect(jsonPath("$.tasks[0].id").value(newerTaskId.toString()))
        .andExpect(jsonPath("$.tasks[1].id").value(olderTaskId.toString()));
  }

  @Test
  @DisplayName("태스크 업데이트는 소프트 삭제를 제외하고 생성 시각 오름차순으로 응답하며 빈 metadata를 생략한다")
  void listsLiveUpdatesInCreatedAtAscendingOrder() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-task-update-order@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID taskId = insertTask(workspaceId, projectId);
    addMember(workspaceId, caller.id());
    UUID olderUpdateId =
        insertUpdate(workspaceId, projectId, taskId, "먼저", Instant.parse("2026-08-20T00:00:00Z"));
    UUID newerUpdateId =
        insertUpdate(workspaceId, projectId, taskId, "나중", Instant.parse("2026-08-21T00:00:00Z"));
    UUID deletedUpdateId =
        insertUpdate(workspaceId, projectId, taskId, "삭제됨", Instant.parse("2026-08-22T00:00:00Z"));
    jdbcTemplate.update(
        "UPDATE task_updates SET deleted_at = ? WHERE id = ?",
        Timestamp.from(Instant.now()),
        deletedUpdateId);

    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}/updates", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.updates.length()").value(2))
        .andExpect(jsonPath("$.updates[0].id").value(olderUpdateId.toString()))
        .andExpect(jsonPath("$.updates[1].id").value(newerUpdateId.toString()))
        .andExpect(jsonPath("$.updates[0].metadata").doesNotExist());
  }

  @Test
  @DisplayName("링크가 없는 태스크의 context는 null 대신 빈 배열을 응답한다")
  void returnsEmptyArraysForTaskWithoutContext() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-task-empty-context@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID taskId = insertTask(workspaceId, projectId);
    addMember(workspaceId, caller.id());

    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}/context", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.memories").isArray())
        .andExpect(jsonPath("$.memories").isEmpty())
        .andExpect(jsonPath("$.source_refs").isArray())
        .andExpect(jsonPath("$.source_refs").isEmpty());
  }

  @Test
  @DisplayName("태스크 context는 다른 워크스페이스와 소프트 삭제 항목을 제외하고 생성 시각 내림차순으로 응답한다")
  void filtersAndOrdersTaskContext() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-task-context-order@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID taskId = insertTask(workspaceId, projectId);
    UUID otherWorkspaceId = insertWorkspace();
    addMember(workspaceId, caller.id());
    UUID olderMemoryId = insertMemory(workspaceId, "먼저", Instant.parse("2026-08-20T00:00:00Z"));
    UUID newerMemoryId = insertMemory(workspaceId, "나중", Instant.parse("2026-08-21T00:00:00Z"));
    UUID deletedMemoryId = insertMemory(workspaceId, "삭제됨", Instant.parse("2026-08-22T00:00:00Z"));
    UUID otherMemoryId =
        insertMemory(otherWorkspaceId, "다른 워크스페이스", Instant.parse("2026-08-23T00:00:00Z"));
    UUID olderSourceRefId =
        insertSourceRef(workspaceId, "먼저", Instant.parse("2026-08-20T00:00:00Z"));
    UUID newerSourceRefId =
        insertSourceRef(workspaceId, "나중", Instant.parse("2026-08-21T00:00:00Z"));
    UUID deletedSourceRefId =
        insertSourceRef(workspaceId, "삭제됨", Instant.parse("2026-08-22T00:00:00Z"));
    UUID otherSourceRefId =
        insertSourceRef(otherWorkspaceId, "다른 워크스페이스", Instant.parse("2026-08-23T00:00:00Z"));
    jdbcTemplate.update(
        "UPDATE confirmed_memories SET deleted_at = ? WHERE id = ?",
        Timestamp.from(Instant.now()),
        deletedMemoryId);
    jdbcTemplate.update(
        "UPDATE source_refs SET deleted_at = ? WHERE id = ?",
        Timestamp.from(Instant.now()),
        deletedSourceRefId);
    for (UUID memoryId :
        new UUID[] {olderMemoryId, newerMemoryId, deletedMemoryId, otherMemoryId}) {
      link(workspaceId, taskId, "MEMORY", memoryId);
    }
    for (UUID sourceRefId :
        new UUID[] {olderSourceRefId, newerSourceRefId, deletedSourceRefId, otherSourceRefId}) {
      link(workspaceId, taskId, "SOURCE_OBJECT", sourceRefId);
    }

    mockMvc
        .perform(authorized(get("/api/tasks/{taskId}/context", taskId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.memories.length()").value(2))
        .andExpect(jsonPath("$.memories[0].id").value(newerMemoryId.toString()))
        .andExpect(jsonPath("$.memories[1].id").value(olderMemoryId.toString()))
        .andExpect(jsonPath("$.source_refs.length()").value(2))
        .andExpect(jsonPath("$.source_refs[0].id").value(newerSourceRefId.toString()))
        .andExpect(jsonPath("$.source_refs[1].id").value(olderSourceRefId.toString()));
  }

  @Test
  @DisplayName("관리자가 상태를 재정렬하고 기본 상태로 설정하면 웹 작업 생성에 반영되고, 상태 삭제 시 작업을 대체 상태로 옮긴다")
  void reassignsWorkWithoutLosingLabelsOrDates() throws Exception {
    UUID userId = userService.findOrCreate("web-workflow@momens.works", "관리자", null).id();
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, userId);
    String base = "/api/projects/" + projectId;
    addMember(workspaceId, userId);
    String createState =
        """
        {"name":"Review","color":"#0099ee","status":"in_progress"}
        """;
    mockMvc
        .perform(json(post(base + "/states"), userId, createState))
        .andExpect(status().isForbidden());
    jdbcTemplate.update(
        "update workspace_members set role='admin' where workspace_id=? and user_id=?",
        workspaceId,
        userId);
    String initial =
        mockMvc
            .perform(authorized(get(base + "/workflow"), userId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.states.length()").value(5))
            .andExpect(jsonPath("$.states[0].is_default").value(true))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String replacement = JsonPath.read(initial, "$.states[3].id");
    String state =
        mockMvc
            .perform(json(post(base + "/states"), userId, createState))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.states[3].name").value("Review"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String stateId = JsonPath.read(state, "$.states[3].id");
    mockMvc
        .perform(
            json(
                patch(base + "/states/" + stateId),
                userId,
                """
                {"position":0,"is_default":true}
                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.states[2].is_default").value(true))
        .andExpect(jsonPath("$.states[2].id").value(stateId))
        .andExpect(jsonPath("$.states[0].is_default").value(false));
    for (String name : List.of("A", "B")) {
      mockMvc
          .perform(
              json(
                  post(base + "/labels"),
                  userId,
                  """
                  {"name":"%s","color":"#113355"}
                  """
                      .formatted(name)))
          .andExpect(status().isOk());
    }
    String labels =
        mockMvc
            .perform(authorized(get(base + "/workflow"), userId))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String first = JsonPath.read(labels, "$.labels[0].id");
    String second = JsonPath.read(labels, "$.labels[1].id");
    String created =
        mockMvc
            .perform(
                json(
                    post(base + "/tasks"),
                    userId,
                    """
                    {"title":"New work","label_ids":["%s","%s"],"start_date":"2027-01-01","due_date":"2027-01-03"}
                    """
                        .formatted(first, second)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.state_id").value(stateId))
            .andExpect(jsonPath("$.status").value("in_progress"))
            .andExpect(jsonPath("$.label_ids.length()").value(2))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String taskId = JsonPath.read(created, "$.id");
    mockMvc
        .perform(
            json(
                patch("/api/tasks/" + taskId),
                userId,
                """
                {"start_date":"2027-01-04"}
                """))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(authorized(delete(base + "/states/" + stateId), userId))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            authorized(
                delete(base + "/states/" + stateId + "?replacement_id=" + replacement), userId))
        .andExpect(status().isOk());
    mockMvc
        .perform(authorized(delete(base + "/labels/" + first), userId))
        .andExpect(status().isOk());
    mockMvc
        .perform(authorized(get("/api/tasks/" + taskId), userId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("done"))
        .andExpect(jsonPath("$.state_id").value(replacement))
        .andExpect(jsonPath("$.label_ids", contains(second)))
        .andExpect(jsonPath("$.start_date").value("2027-01-01"))
        .andExpect(jsonPath("$.signal_count").value(0));
    mockMvc
        .perform(
            json(
                patch("/api/tasks/" + taskId),
                userId,
                """
                {"status":"todo","label_ids":[],"start_date":null}
                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.state_id").value((String) JsonPath.read(initial, "$.states[1].id")))
        .andExpect(jsonPath("$.label_ids").isEmpty())
        .andExpect(jsonPath("$.start_date").doesNotExist());
  }

  @Test
  @DisplayName("다른 프로젝트의 상태나 라벨은 작업에 지정할 수 없다")
  void rejectsForeignWorkflowFields() throws Exception {
    UUID userId = userService.findOrCreate("web-task-isolation@momens.works", "관리자", null).id();
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, userId);
    UUID other = insertProject(workspaceId, userId);
    jdbcTemplate.update(
        "insert into workspace_members(workspace_id,user_id,role) values(?,?,'admin')",
        workspaceId,
        userId);
    String def =
        mockMvc
            .perform(
                json(
                    post("/api/projects/" + other + "/labels"),
                    userId,
                    """
                    {"name":"Other","color":"#334455"}
                    """))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String labelId = JsonPath.read(def, "$.labels[0].id");
    String stateId = JsonPath.read(def, "$.states[0].id");
    mockMvc
        .perform(
            json(
                post("/api/projects/" + projectId + "/tasks"),
                userId,
                """
                {"title":"Task","label_ids":["%s"]}
                """
                    .formatted(labelId)))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            json(
                post("/api/projects/" + projectId + "/tasks"),
                userId,
                """
                {"title":"Task","state_id":"%s"}
                """
                    .formatted(stateId)))
        .andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("마일스톤 이름과 날짜를 수정하고 삭제해도 작업은 유지되며 오래된 버전의 요청은 연결을 해제하지 않는다")
  void preservesTasksOnMilestoneDeletion() throws Exception {
    UUID userId = userService.findOrCreate("web-task-milestone@momens.works", "멤버", null).id();
    UUID workspaceId = insertWorkspace();
    UUID projectId = insertProject(workspaceId, userId);
    addMember(workspaceId, userId);
    String base = "/api/projects/" + projectId;
    String created =
        mockMvc
            .perform(
                json(
                    post(base + "/milestones"),
                    userId,
                    """
                    {"name":"Alpha","target_date":"2027-01-01"}
                    """))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String milestoneId = JsonPath.read(created, "$.id");
    String path = "/api/milestones/" + milestoneId;
    String task =
        mockMvc
            .perform(
                json(
                    post(base + "/tasks"),
                    userId,
                    """
                    {"title":"Migrate","milestone_id":"%s"}
                    """
                        .formatted(milestoneId)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String taskId = JsonPath.read(task, "$.id");
    mockMvc
        .perform(
            json(
                patch(path),
                userId,
                """
                {"name":"Beta","target_date":null,"version":0}
                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Beta"))
        .andExpect(jsonPath("$.target_date").doesNotExist())
        .andExpect(jsonPath("$.version").value(1));
    mockMvc
        .perform(authorized(delete(path + "?version=0"), userId))
        .andExpect(status().isConflict());
    mockMvc
        .perform(authorized(get("/api/tasks/" + taskId), userId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.milestone_id").value(milestoneId));
    mockMvc
        .perform(authorized(delete(path + "?version=1"), userId))
        .andExpect(status().isNoContent());
    mockMvc
        .perform(authorized(get("/api/tasks/" + taskId), userId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.milestone_id").doesNotExist());
  }

  private MockHttpServletRequestBuilder json(
      MockHttpServletRequestBuilder builder, UUID userId, String body) {
    return authorized(builder, userId).contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private MockHttpServletRequestBuilder authorized(
      MockHttpServletRequestBuilder builder, UUID userId) {
    return builder
        .header("Authorization", "Bearer " + accessTokens.issueAccessToken(userId))
        .header("API-Version", "1");
  }

  private UUID insertWorkspace() {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, '모멘스', ?)", id, "web-task-" + id);
    return id;
  }

  private UUID insertProject(UUID workspaceId, UUID ownerId) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO projects (id, workspace_id, name, owner_id) VALUES (?, ?, '프로젝트', ?)",
        id,
        workspaceId,
        ownerId);
    return id;
  }

  private Timestamp seedPreviousUpdate(UUID taskId) {
    Timestamp previous = Timestamp.from(Instant.parse("2026-01-01T00:00:00Z"));
    jdbcTemplate.update("UPDATE tasks SET updated_at = ? WHERE id = ?", previous, taskId);
    return previous;
  }

  private UUID insertTask(UUID workspaceId, UUID projectId) {
    return insertTask(workspaceId, projectId, "MOM-100");
  }

  private UUID insertTask(UUID workspaceId, UUID projectId, String label) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO tasks (id, workspace_id, project_id, label, title, status, priority, origin_type) VALUES (?, ?, ?, ?, '태스크', 'todo', 'medium', 'manual')",
        id,
        workspaceId,
        projectId,
        label);
    return id;
  }

  private UUID insertSignalTask(UUID workspaceId, UUID projectId, String label, UUID signalId) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO tasks (id, workspace_id, project_id, label, title, status, priority, origin_type, origin_signal_id) VALUES (?, ?, ?, ?, '태스크', 'todo', 'medium', 'signal', ?)",
        id,
        workspaceId,
        projectId,
        label,
        signalId);
    return id;
  }

  private UUID insertSignal(UUID workspaceId, UUID projectId, String title) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO signals (id, workspace_id, project_id, type, title, description) VALUES (?, ?, ?, 'decision', ?, '설명')",
        id,
        workspaceId,
        projectId,
        title);
    return id;
  }

  private UUID insertUpdate(
      UUID workspaceId, UUID projectId, UUID taskId, String body, Instant createdAt) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO task_updates (id, workspace_id, project_id, task_id, body, kind, metadata, created_at, updated_at) VALUES (?, ?, ?, ?, ?, 'comment', '{}'::jsonb, ?, ?)",
        id,
        workspaceId,
        projectId,
        taskId,
        body,
        Timestamp.from(createdAt),
        Timestamp.from(createdAt));
    return id;
  }

  private UUID insertMemory(UUID workspaceId, String title, Instant createdAt) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO confirmed_memories (id, workspace_id, memory_type, title, created_at, updated_at) VALUES (?, ?, 'DECISION', ?, ?, ?)",
        id,
        workspaceId,
        title,
        Timestamp.from(createdAt),
        Timestamp.from(createdAt));
    return id;
  }

  private UUID insertSourceRef(UUID workspaceId, String title, Instant createdAt) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO source_refs (id, workspace_id, source_type, source_object_type, source_object_id, title, created_at, updated_at) VALUES (?, ?, 'NOTION', 'PAGE', ?, ?, ?, ?)",
        id,
        workspaceId,
        "page-" + id,
        title,
        Timestamp.from(createdAt),
        Timestamp.from(createdAt));
    return id;
  }

  private void addMember(UUID workspaceId, UUID userId) {
    jdbcTemplate.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, 'member')",
        workspaceId,
        userId);
  }

  private void link(UUID workspaceId, UUID taskId, String toType, UUID toId) {
    jdbcTemplate.update(
        "INSERT INTO entity_relations (id, workspace_id, from_entity_type, from_entity_id, relation_type, to_entity_type, to_entity_id) VALUES (?, ?, 'TASK', ?, 'LINKED_TO', ?, ?)",
        UUID.randomUUID(),
        workspaceId,
        taskId,
        toType,
        toId);
  }
}
