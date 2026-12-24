package works.momens.server.web.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.util.UUID;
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
class WebProjectLinkIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenTestFactory accessTokens;
  @Autowired private UserService userService;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName(
      "프로젝트에 메모리를 연결하면 snapshot의 project_contexts에 나오고 수정 시각이 바뀌며, 해제하면 사라지고 다시 해제하면 404로 응답한다")
  void linksAndUnlinksProjectMemory() throws Exception {
    UserProfile caller = userService.findOrCreate("web-project-link@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    addMember(workspaceId, caller.id());
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID memoryId = insertMemory(workspaceId);
    Timestamp updatedAtBefore = updatedAt("projects", projectId);

    for (int attempt = 0; attempt < 2; attempt++) {
      mockMvc
          .perform(
              authorized(
                  post("/api/projects/{projectId}/memories/{memoryId}", projectId, memoryId),
                  caller.id()))
          .andExpect(status().isCreated())
          .andExpect(jsonPath("$.message").value("linked"));
    }
    assertThat(updatedAt("projects", projectId)).isAfter(updatedAtBefore);
    // 동시 요청으로 같은 연결이 두 행 생긴 상황. entity_relations에는 UNIQUE 제약이 없다.
    jdbcTemplate.update(
        "INSERT INTO entity_relations (id, workspace_id, from_entity_type, from_entity_id, relation_type, to_entity_type, to_entity_id) VALUES (?, ?, 'PROJECT', ?, 'LINKED_TO', 'MEMORY', ?)",
        UUID.randomUUID(),
        workspaceId,
        projectId,
        memoryId);
    mockMvc
        .perform(snapshot(workspaceId, caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.project_contexts.length()").value(1))
        .andExpect(jsonPath("$.project_contexts[0].project_id").value(projectId.toString()))
        .andExpect(jsonPath("$.project_contexts[0].memories[*].id", contains(memoryId.toString())));

    mockMvc
        .perform(
            authorized(
                delete("/api/projects/{projectId}/memories/{memoryId}", projectId, memoryId),
                caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("unlinked"));
    mockMvc
        .perform(snapshot(workspaceId, caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.project_contexts").isEmpty());
    mockMvc
        .perform(
            authorized(
                delete("/api/projects/{projectId}/memories/{memoryId}", projectId, memoryId),
                caller.id()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("CONTEXT_LINK_NOT_FOUND"));
  }

  @Test
  @DisplayName(
      "마일스톤에 관련 프로젝트, 근거 메모리, 근거 링크를 연결하면 snapshot의 milestone_contexts와 source_refs에 나오고, 해제하면 사라진다")
  void linksAndUnlinksMilestoneContext() throws Exception {
    UserProfile caller = userService.findOrCreate("web-milestone-link@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    addMember(workspaceId, caller.id());
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID relatedProjectId = insertProject(workspaceId, caller.id());
    UUID milestoneId = insertMilestone(projectId);
    UUID memoryId = insertMemory(workspaceId);
    Timestamp updatedAtBefore = updatedAt("milestones", milestoneId);

    mockMvc
        .perform(
            authorized(
                post(
                    "/api/milestones/{milestoneId}/projects/{projectId}",
                    milestoneId,
                    relatedProjectId),
                caller.id()))
        .andExpect(status().isCreated());
    mockMvc
        .perform(
            authorized(
                post("/api/milestones/{milestoneId}/memories/{memoryId}", milestoneId, memoryId),
                caller.id()))
        .andExpect(status().isCreated());
    String created =
        mockMvc
            .perform(
                authorized(
                        post("/api/milestones/{milestoneId}/source-refs", milestoneId), caller.id())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"source_url\":\"https://example.com/spec\",\"title\":\"요구사항\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.message").value("linked"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String sourceRefId = JsonPath.read(created, "$.id");
    assertThat(updatedAt("milestones", milestoneId)).isAfter(updatedAtBefore);

    mockMvc
        .perform(snapshot(workspaceId, caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.milestone_contexts.length()").value(1))
        .andExpect(jsonPath("$.milestone_contexts[0].milestone_id").value(milestoneId.toString()))
        .andExpect(
            jsonPath(
                "$.milestone_contexts[0].related_project_ids",
                contains(relatedProjectId.toString())))
        .andExpect(
            jsonPath("$.milestone_contexts[0].memories[*].id", contains(memoryId.toString())))
        .andExpect(jsonPath("$.milestone_contexts[0].source_refs[*].id", contains(sourceRefId)))
        .andExpect(jsonPath("$.source_refs[*].id", contains(sourceRefId)))
        .andExpect(jsonPath("$.project_contexts").isEmpty());

    mockMvc
        .perform(
            authorized(
                delete(
                    "/api/milestones/{milestoneId}/projects/{projectId}",
                    milestoneId,
                    relatedProjectId),
                caller.id()))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            authorized(
                delete("/api/milestones/{milestoneId}/memories/{memoryId}", milestoneId, memoryId),
                caller.id()))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            authorized(
                delete(
                    "/api/milestones/{milestoneId}/source-refs/{sourceRefId}",
                    milestoneId,
                    sourceRefId),
                caller.id()))
        .andExpect(status().isOk());
    mockMvc
        .perform(snapshot(workspaceId, caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.milestone_contexts").isEmpty());
  }

  @Test
  @DisplayName("다른 워크스페이스의 메모리나 프로젝트, 없는 메모리와 마일스톤을 연결하면 거부하고, 멤버가 아니면 403으로 응답한다")
  void rejectsInvalidTargetsAndNonMembers() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-project-link-reject@momens.works", "홍길동", null);
    UserProfile outsider =
        userService.findOrCreate("web-project-link-outsider@momens.works", "김철수", null);
    UUID workspaceId = insertWorkspace();
    addMember(workspaceId, caller.id());
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID milestoneId = insertMilestone(projectId);
    UUID otherWorkspaceId = insertWorkspace();
    UUID otherMemoryId = insertMemory(otherWorkspaceId);
    UUID otherProjectId = insertProject(otherWorkspaceId, caller.id());

    mockMvc
        .perform(
            authorized(
                post("/api/projects/{projectId}/memories/{memoryId}", projectId, otherMemoryId),
                caller.id()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("CONTEXT_CROSS_WORKSPACE_LINK_NOT_ALLOWED"));
    mockMvc
        .perform(
            authorized(
                post(
                    "/api/milestones/{milestoneId}/projects/{projectId}",
                    milestoneId,
                    otherProjectId),
                caller.id()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("CONTEXT_CROSS_WORKSPACE_LINK_NOT_ALLOWED"));
    mockMvc
        .perform(
            authorized(
                post(
                    "/api/milestones/{milestoneId}/memories/{memoryId}",
                    milestoneId,
                    UUID.randomUUID()),
                caller.id()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("MEMORY_NOT_FOUND"));
    mockMvc
        .perform(
            authorized(
                post(
                    "/api/milestones/{milestoneId}/memories/{memoryId}",
                    UUID.randomUUID(),
                    otherMemoryId),
                caller.id()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));
    mockMvc
        .perform(
            authorized(
                post("/api/projects/{projectId}/memories/{memoryId}", projectId, otherMemoryId),
                outsider.id()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("AUTH_FORBIDDEN"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM entity_relations WHERE workspace_id = ?",
                Long.class,
                workspaceId))
        .isZero();
  }

  @Test
  @DisplayName("삭제된 관련 프로젝트와 메모리는 snapshot의 컨텍스트에서 제외하고, task_contexts처럼 연결이 남아 있으면 빈 목록으로 항목을 남긴다")
  void excludesDeletedTargetsFromSnapshot() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-project-link-deleted@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    addMember(workspaceId, caller.id());
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID relatedProjectId = insertProject(workspaceId, caller.id());
    UUID milestoneId = insertMilestone(projectId);
    UUID memoryId = insertMemory(workspaceId);
    mockMvc
        .perform(
            authorized(
                post(
                    "/api/milestones/{milestoneId}/projects/{projectId}",
                    milestoneId,
                    relatedProjectId),
                caller.id()))
        .andExpect(status().isCreated());
    mockMvc
        .perform(
            authorized(
                post("/api/projects/{projectId}/memories/{memoryId}", projectId, memoryId),
                caller.id()))
        .andExpect(status().isCreated());

    jdbcTemplate.update("UPDATE projects SET deleted_at = NOW() WHERE id = ?", relatedProjectId);
    jdbcTemplate.update("UPDATE confirmed_memories SET deleted_at = NOW() WHERE id = ?", memoryId);

    mockMvc
        .perform(snapshot(workspaceId, caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.project_contexts[0].project_id").value(projectId.toString()))
        .andExpect(jsonPath("$.project_contexts[0].memories").isEmpty())
        .andExpect(jsonPath("$.milestone_contexts[0].milestone_id").value(milestoneId.toString()))
        .andExpect(jsonPath("$.milestone_contexts[0].related_project_ids").isEmpty());
  }

  @Test
  @DisplayName("여러 메모리를 연결하면 snapshot에 처음 연결한 시각 내림차순으로 나오고, 마일스톤의 version은 바뀌지 않는다")
  void ordersLinksByFirstLinkedAtAndKeepsMilestoneVersion() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-milestone-link-order@momens.works", "홍길동", null);
    UUID workspaceId = insertWorkspace();
    addMember(workspaceId, caller.id());
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID milestoneId = insertMilestone(projectId);
    UUID first = insertMemory(workspaceId);
    UUID second = insertMemory(workspaceId);
    Long versionBefore = milestoneVersion(milestoneId);

    for (UUID memoryId : new UUID[] {first, second}) {
      mockMvc
          .perform(
              authorized(
                  post("/api/milestones/{milestoneId}/memories/{memoryId}", milestoneId, memoryId),
                  caller.id()))
          .andExpect(status().isCreated());
    }

    mockMvc
        .perform(snapshot(workspaceId, caller.id()))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath(
                "$.milestone_contexts[0].memories[*].id",
                contains(second.toString(), first.toString())));
    assertThat(milestoneVersion(milestoneId)).isEqualTo(versionBefore);
  }

  @Test
  @DisplayName("소속 프로젝트가 삭제된 마일스톤은 COMMON_NOT_FOUND로, 마일스톤 워크스페이스의 멤버가 아니면 AUTH_FORBIDDEN으로 거부한다")
  void rejectsMilestoneOfDeletedProjectAndNonMember() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-milestone-link-scope@momens.works", "홍길동", null);
    UserProfile outsider =
        userService.findOrCreate("web-milestone-link-scope-outsider@momens.works", "김철수", null);
    UUID workspaceId = insertWorkspace();
    addMember(workspaceId, caller.id());
    UUID projectId = insertProject(workspaceId, caller.id());
    UUID milestoneId = insertMilestone(projectId);
    UUID memoryId = insertMemory(workspaceId);

    mockMvc
        .perform(
            authorized(
                post("/api/milestones/{milestoneId}/memories/{memoryId}", milestoneId, memoryId),
                outsider.id()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("AUTH_FORBIDDEN"));
    jdbcTemplate.update("UPDATE projects SET deleted_at = NOW() WHERE id = ?", projectId);
    mockMvc
        .perform(
            authorized(
                post("/api/milestones/{milestoneId}/memories/{memoryId}", milestoneId, memoryId),
                caller.id()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));
  }

  private Long milestoneVersion(UUID milestoneId) {
    return jdbcTemplate.queryForObject(
        "SELECT version FROM milestones WHERE id = ?", Long.class, milestoneId);
  }

  private MockHttpServletRequestBuilder snapshot(UUID workspaceId, UUID userId) {
    return authorized(get("/api/workspaces/{workspaceId}/snapshot", workspaceId), userId);
  }

  private MockHttpServletRequestBuilder authorized(
      MockHttpServletRequestBuilder builder, UUID userId) {
    return builder
        .header("Authorization", "Bearer " + accessTokens.issueAccessToken(userId))
        .header("API-Version", "1");
  }

  private Timestamp updatedAt(String table, UUID id) {
    return jdbcTemplate.queryForObject(
        "SELECT updated_at FROM " + table + " WHERE id = ?", Timestamp.class, id);
  }

  private UUID insertWorkspace() {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, '모멘스', ?)", id, "web-link-" + id);
    return id;
  }

  private void addMember(UUID workspaceId, UUID userId) {
    jdbcTemplate.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, 'member')",
        workspaceId,
        userId);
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

  private UUID insertMilestone(UUID projectId) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO milestones (id, project_id, name, progress) VALUES (?, ?, '마일스톤', 0)",
        id,
        projectId);
    return id;
  }

  private UUID insertMemory(UUID workspaceId) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO confirmed_memories (id, workspace_id, memory_type, title) VALUES (?, ?, 'DECISION', '결정')",
        id,
        workspaceId);
    return id;
  }
}
