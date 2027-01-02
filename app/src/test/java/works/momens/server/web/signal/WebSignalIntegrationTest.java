package works.momens.server.web.signal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.UserService;

@SpringBootTest
@AutoConfigureMockMvc
class WebSignalIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenTestFactory accessTokens;
  @Autowired private UserService userService;
  @Autowired private JdbcTemplate jdbcTemplate;

  private UUID workspace;
  private UUID project;
  private UUID user;
  private UUID first;
  private UUID second;

  @BeforeEach
  void fixture() {
    user = userService.findOrCreate("web-signals@momens.works", "김철수", null).id();
    workspace = insertWorkspace("web-" + UUID.randomUUID().toString().substring(0, 10));
    addMember(workspace, user, "owner");
    project = insertProject(workspace, user, "웹 프로젝트");
    first = insertSignal(workspace, project, "risk", "Release risk", "일정", "확인 필요");
    second = insertSignal(workspace, project, "decision", "Release decision", null, null);
  }

  @Test
  @DisplayName("프로젝트 안에서 검색한 시그널과 근거를 페이지별로 조회한다")
  void listsEvidenceAndPagesBySearchWithinProject() throws Exception {
    UUID ref = insertSourceRef(workspace, "figma", "검토", null, "본문", "https://f/1");
    insertEvidence(workspace, first, ref, 0, "화면", "변경", "일정");
    insertSignal(workspace, project, "risk", "unrelated", null, null);
    var list = get("/api/projects/{id}/signals", project);
    String response =
        perform(list.param("q", "release").param("limit", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.pending_count").value(2))
            .andExpect(jsonPath("$.processed_count").value(0))
            .andExpect(jsonPath("$.signals.length()").value(1))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String cursor = JsonPath.read(response, "$.next_cursor");
    String row = JsonPath.read(response, "$.signals[0].id");
    perform(
            get("/api/projects/{id}/signals", project)
                .param("q", "release")
                .param("cursor", cursor))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.signals.length()").value(1))
        .andExpect(
            jsonPath("$.signals[0].id")
                .value(first.toString().equals(row) ? second.toString() : first.toString()));
    perform(get("/api/signals/{id}", first))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.evidence[0].source_url").value("https://f/1"))
        .andExpect(jsonPath("$.evidence[0].change").value("변경"));
    jdbcTemplate.update("UPDATE source_refs SET deleted_at = now() WHERE id = ?", ref);
    perform(get("/api/signals/{id}", first))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.evidence.length()").value(0));
  }

  @Test
  @DisplayName("시그널을 한 번만 작업으로 바꾸고 다른 시그널을 같은 작업에 연결한다")
  void convertsOnceAndAttachesAnotherSignalToSameTask() throws Exception {
    String edited =
        """
        {"title":"수정한 제목","description":"수정한 본문","start_date":"2027-01-01"}
        """;
    String response =
        action(first, "convert-to-task", edited)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.action.type").value("convert_to_task"))
            .andExpect(jsonPath("$.action.task_title").value("수정한 제목"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String task = JsonPath.read(response, "$.action.task_id");
    action(first, "convert-to-task", edited)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.action.task_id").value(task));
    var link = body("task_id", task);
    action(second, "link-task", link)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.action.type").value("link_to_task"));
    action(second, "link-task", link).andExpect(status().isOk());
    action(second, "dismiss", "").andExpect(status().isConflict());
    action(first, "restore", body("action_id", JsonPath.read(response, "$.action.id")))
        .andExpect(status().isConflict());
    perform(get("/api/tasks/{id}/signals", task))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.signals.length()").value(2));
    perform(get("/api/projects/{id}/signals", project).param("state", "processed"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pending_count").value(0))
        .andExpect(jsonPath("$.processed_count").value(2));
    perform(get("/api/mobile/signals/{id}", second)).andExpect(status().isNotFound());
    UUID other = insertProject(workspace, user, "다른 프로젝트");
    UUID foreign = insertSignal(workspace, other, "risk", "다른 작업", null, null);
    action(foreign, "link-task", link).andExpect(status().isNotFound());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT origin_signal_id FROM tasks WHERE id = ?",
                UUID.class,
                UUID.fromString(task)))
        .isEqualTo(first);
    perform(get("/api/tasks/{id}", task))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.signal_count").value(2));
    jdbcTemplate.update("UPDATE tasks SET deleted_at = now() WHERE id = ?", UUID.fromString(task));
    perform(get("/api/signals/{id}", second))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.action.task_id").value(task))
        .andExpect(jsonPath("$.action.task_title").doesNotExist());
    var third = insertSignal(workspace, project, "risk", "삭제된 작업", null, null);
    action(third, "link-task", link).andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("동시 연결과 전환 중 먼저 처리된 작업과 이벤트만 저장한다")
  void concurrentLinkAndConversionCommitOnlyWinningTaskAndEvent() throws Exception {
    String edited = body("title", "전환");
    var result =
        action(first, "convert-to-task", edited)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String link = body("task_id", JsonPath.read(result, "$.action.task_id"));
    var gate = new CyclicBarrier(2);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var linked =
          pool.submit(() -> {
            gate.await();
            return action(second, "link-task", link).andReturn().getResponse().getStatus();
          });
      var converted =
          pool.submit(() -> {
            gate.await();
            return action(second, "convert-to-task", edited).andReturn().getResponse().getStatus();
          });
      assertThat(List.of(linked.get(), converted.get())).containsExactlyInAnyOrder(200, 409);
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT count(*) FROM tasks WHERE origin_signal_id = ?", Integer.class, second))
          .isEqualTo(converted.get() == 200 ? 1 : 0);
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT count(*) FROM outbox_events WHERE workspace_id = ? AND event_type IN ('signal.linked_to_task','signal.converted_to_task')",
                  Integer.class,
                  workspace))
          .isEqualTo(2);
    }
  }

  @Test
  @DisplayName("지정한 무시 처리만 복원하고 이력을 남긴다")
  void restoresOnlySpecifiedDismissalWithoutErasingHistory() throws Exception {
    var dismiss =
        action(first, "dismiss", "")
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id = JsonPath.read(dismiss, "$.action.id");
    String restore = body("action_id", id);
    action(first, "restore", restore)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.action").doesNotExist());
    perform(get("/api/mobile/signals/{id}", first)).andExpect(status().isOk());
    var again =
        action(first, "dismiss", "")
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String next = JsonPath.read(again, "$.action.id");
    assertThat(next).isNotEqualTo(id);
    action(first, "restore", restore)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.action.id").value(next));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM signal_actions WHERE signal_id = ?", Integer.class, first))
        .isEqualTo(2);
  }

  @Test
  @DisplayName("비회원과 삭제된 시그널의 요청을 거부한다")
  void rejectsNonMemberAndDeletedSignal() throws Exception {
    UUID owner = user;
    user = userService.findOrCreate("web-outsider@momens.works", "외부", null).id();
    perform(get("/api/projects/{id}/signals", project)).andExpect(status().isForbidden());
    perform(get("/api/signals/{id}", first)).andExpect(status().isForbidden());
    action(first, "dismiss", "").andExpect(status().isForbidden());
    user = owner;
    jdbcTemplate.update("UPDATE signals SET deleted_at = now() WHERE id = ?", first);
    perform(get("/api/signals/{id}", first)).andExpect(status().isNotFound());
    action(first, "dismiss", "").andExpect(status().isNotFound());
  }

  private String body(String key, String id) {
    return """
    {"%s":"%s"}
    """
        .formatted(key, id);
  }

  private ResultActions action(UUID signal, String action, String body) throws Exception {
    return perform(
        post("/api/signals/{id}/actions/{action}", signal, action)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc.perform(
        request
            .header("Authorization", "Bearer " + accessTokens.issueAccessToken(user))
            .header("API-Version", "1"));
  }

  private UUID insertWorkspace(String slug) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, ?, ?)", id, "모멘스", slug);
    return id;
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

  private UUID insertSignal(
      UUID workspaceId,
      UUID projectId,
      String type,
      String title,
      String impact,
      String minsuSuggestion) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO signals (id, workspace_id, project_id, type, title, description, impact,"
            + " minsu_suggestion) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        id,
        workspaceId,
        projectId,
        type,
        title,
        "본문",
        impact,
        minsuSuggestion);
    return id;
  }

  private UUID insertSourceRef(
      UUID workspaceId, String sourceType, String title, String snippet, String text, String url) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO source_refs (id, workspace_id, source_type, source_object_type,"
            + " source_object_id, title, snippet, text, source_url)"
            + " VALUES (?, ?, ?, 'FILE_COMMENT', 'obj-1', ?, ?, ?, ?)",
        id,
        workspaceId,
        sourceType,
        title,
        snippet,
        text,
        url);
    return id;
  }

  private void insertEvidence(
      UUID workspaceId,
      UUID signalId,
      UUID sourceRefId,
      int sortOrder,
      String target,
      String change,
      String impact) {
    jdbcTemplate.update(
        "INSERT INTO signal_evidence (workspace_id, signal_id, source_ref_id, sort_order, target,"
            + " \"change\", impact) VALUES (?, ?, ?, ?, ?, ?, ?)",
        workspaceId,
        signalId,
        sourceRefId,
        sortOrder,
        target,
        change,
        impact);
  }
}
