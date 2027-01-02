package works.momens.server.web.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.UserService;

/** 워크스페이스를 삭제하면 모든 모듈의 데이터가 함께 지워지고 삭제 이벤트가 기록되는지 실제 PostgreSQL로 검증합니다. */
@SpringBootTest
@AutoConfigureMockMvc
class WebWorkspaceDeleteIntegrationTest extends AbstractPostgresIntegrationTest {

  /** 워크스페이스를 삭제하면 외래 키의 CASCADE로 함께 지워지는 테이블을 {@code deleted}로 구합니다. */
  private static final String DELETED_TABLES =
      """
      WITH RECURSIVE deleted(id) AS (
        SELECT 'workspaces'::regclass::oid
        UNION
        SELECT fk.conrelid FROM pg_constraint fk JOIN deleted ON fk.confrelid = deleted.id
        WHERE fk.contype = 'f' AND fk.confdeltype = 'c')
      """;

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenTestFactory accessTokens;
  @Autowired private UserService userService;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("owner가 삭제하면 outbox 이벤트를 제외한 데이터가 모두 지워지고 삭제 이벤트를 한 건 기록한다")
  void ownerDeletesWorkspaceWithAllData() throws Exception {
    UUID owner = user();
    UUID workspaceId = createWorkspace(owner, "delete-all-data");
    UUID otherWorkspaceId = createWorkspace(user(), "delete-other");
    UUID connectionId = insertDataOfEveryModule(workspaceId);
    List<String> otherTables = tablesHolding(otherWorkspaceId);
    assertThat(tablesHolding(workspaceId))
        .contains(
            "workspace_members",
            "projects",
            "tasks",
            "task_updates",
            "signals",
            "signal_actions",
            "signal_evidence",
            "minsu_task_draft_generations",
            "minsu_signal_digest_generations",
            "minsu_signal_urgency_evaluations",
            "memory_candidates",
            "confirmed_memories",
            "source_connections");

    deleteWorkspace(workspaceId, owner)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("deleted"));

    assertThat(tablesHolding(workspaceId)).containsExactly("outbox_events");
    assertThat(count("SELECT count(*) FROM workspaces WHERE id = ?", workspaceId)).isZero();
    assertThat(
            count("SELECT count(*) FROM source_credentials WHERE connection_id = ?", connectionId))
        .isZero();
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT aggregate_type, aggregate_id, payload::text AS payload, idempotency_key"
                    + " FROM outbox_events WHERE workspace_id = ?"
                    + " AND event_type = 'workspace.deleted'",
                workspaceId))
        .containsEntry("aggregate_type", "workspace")
        .containsEntry("aggregate_id", workspaceId.toString())
        .containsEntry("payload", "{}")
        .containsEntry("idempotency_key", "workspace.deleted:" + workspaceId);
    assertThat(tablesHolding(otherWorkspaceId)).isEqualTo(otherTables);
  }

  @Test
  @DisplayName("삭제하면 모든 멤버의 목록에서 빠지고 조회와 수정은 404로 응답한다")
  void deletedWorkspaceIsUnreachableForEveryMember() throws Exception {
    UUID owner = user();
    UUID member = user();
    UUID workspaceId = createWorkspace(owner, "delete-unreachable");
    addMember(workspaceId, member, "member");

    deleteWorkspace(workspaceId, owner).andExpect(status().isOk());

    for (UUID userId : List.of(owner, member)) {
      mockMvc
          .perform(authorized(get("/api/workspaces"), userId))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.workspaces").isEmpty());
      for (String path : List.of("", "/snapshot", "/members")) {
        mockMvc
            .perform(authorized(get("/api/workspaces/" + workspaceId + path), userId))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("WORKSPACE_NOT_FOUND"));
      }
      mockMvc
          .perform(
              authorized(patch("/api/workspaces/{id}", workspaceId), userId)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"name\":\"새 이름\"}"))
          .andExpect(status().isNotFound());
    }
    deleteWorkspace(workspaceId, owner).andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("삭제한 워크스페이스의 초대는 수락할 수 없고 slug는 다시 사용할 수 있다")
  void invitationIsGoneAndSlugIsReusable() throws Exception {
    UUID owner = user();
    String inviteeEmail = "delete-invitee-" + UUID.randomUUID() + "@momens.works";
    UUID invitee = userService.findOrCreate(inviteeEmail, "홍길동", null).id();
    UUID workspaceId = createWorkspace(owner, "delete-reuse-slug");
    String token = "delete-invitation-" + workspaceId;
    jdbcTemplate.update(
        "INSERT INTO workspace_invitations (id, workspace_id, email, role, token_hash, expires_at)"
            + " VALUES (?, ?, ?, 'member', ?, NOW() + INTERVAL '1 day')",
        UUID.randomUUID(),
        workspaceId,
        inviteeEmail,
        HexFormat.of()
            .formatHex(
                MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8))));

    deleteWorkspace(workspaceId, owner).andExpect(status().isOk());

    mockMvc
        .perform(
            authorized(post("/api/invitations/accept"), invitee)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("INVITATION_NOT_FOUND"));
    assertThat(createWorkspace(owner, "delete-reuse-slug")).isNotEqualTo(workspaceId);
  }

  @ParameterizedTest
  @ValueSource(strings = {"admin", "member", "stranger"})
  @DisplayName("owner가 아니면 삭제를 403으로 거부하고 아무것도 지우지 않는다")
  void rejectsCallerWhoIsNotOwner(String role) throws Exception {
    UUID caller = user();
    UUID workspaceId = createWorkspace(user(), "delete-denied-" + role);
    if (!role.equals("stranger")) {
      addMember(workspaceId, caller, role);
    }
    List<String> before = tablesHolding(workspaceId);

    deleteWorkspace(workspaceId, caller)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("AUTH_FORBIDDEN"))
        .andExpect(jsonPath("$.error.details.required_role").value("owner"));

    assertThat(tablesHolding(workspaceId)).isEqualTo(before);
    assertThat(
            count(
                "SELECT count(*) FROM outbox_events WHERE workspace_id = ?"
                    + " AND event_type = 'workspace.deleted'",
                workspaceId))
        .isZero();
  }

  @Test
  @DisplayName("workspace_id가 있는 테이블은 워크스페이스와 함께 삭제되는 외래 키를 갖는다")
  void everyWorkspaceTableCascadesOnDelete() {
    List<String> tablesWithoutCascade =
        jdbcTemplate.queryForList(
            """
            SELECT c.relname FROM pg_attribute a
            JOIN pg_class c ON c.oid = a.attrelid AND c.relkind = 'r'
            WHERE a.attname = 'workspace_id' AND NOT a.attisdropped
              AND c.relnamespace = 'public'::regnamespace
              AND NOT EXISTS (
                SELECT 1 FROM pg_constraint fk
                WHERE fk.conrelid = c.oid AND fk.contype = 'f' AND fk.confdeltype = 'c'
                  AND fk.confrelid = 'workspaces'::regclass AND a.attnum = ANY (fk.conkey))
            ORDER BY c.relname
            """,
            String.class);

    // outbox_events는 삭제 이벤트를 남겨야 하고, task_updates는 tasks를 따라 삭제됩니다.
    assertThat(tablesWithoutCascade)
        .as(
            "workspace_id가 있는 테이블은 workspaces를 ON DELETE CASCADE로 참조해야 합니다. 없으면 워크스페이스를 삭제해도 행이 남습니다.")
        .containsExactly("outbox_events", "task_updates");
  }

  @Test
  @DisplayName("워크스페이스를 삭제해도 남는 테이블은 정해져 있다")
  void onlyKnownTablesSurviveWorkspaceDeletion() {
    List<String> survivingTables =
        jdbcTemplate.queryForList(
            DELETED_TABLES
                + """
                SELECT relname FROM pg_class
                WHERE relkind = 'r' AND relnamespace = 'public'::regnamespace
                  AND relname <> 'flyway_schema_history'
                  AND oid NOT IN (SELECT id FROM deleted)
                ORDER BY relname
                """,
            String.class);

    // outbox_events, push_deliveries, oauth2_authorization에는 삭제한 워크스페이스에서 생긴 행이 남습니다.
    // 나머지는 워크스페이스에 속하지 않습니다.
    assertThat(survivingTables)
        .as("워크스페이스에 속한 테이블이면 함께 삭제되도록 ON DELETE CASCADE 외래 키를 추가하고, 속하지 않는 테이블이면 이 목록에 추가합니다.")
        .containsExactly(
            "apple_refresh_tokens",
            "notification_consumer_offsets",
            "oauth2_authorization",
            "oauth2_authorization_consent",
            "oauth2_registered_client",
            "outbox_events",
            "push_deliveries",
            "push_installations",
            "refresh_tokens",
            "signal_consumer_offsets",
            "user_identities",
            "users");
  }

  @Test
  @DisplayName("워크스페이스와 함께 삭제되는 테이블을 참조하는 외래 키는 삭제를 막지 않는다")
  void noForeignKeyBlocksWorkspaceDeletion() {
    List<String> blockingForeignKeys =
        jdbcTemplate.queryForList(
            DELETED_TABLES
                + """
                SELECT conname FROM pg_constraint
                WHERE contype = 'f' AND confdeltype NOT IN ('c', 'n')
                  AND confrelid IN (SELECT id FROM deleted)
                ORDER BY conname
                """,
            String.class);

    // 후보와 메모리는 둘 다 워크스페이스를 따라 삭제되므로 이 외래 키는 삭제를 막지 않습니다.
    assertThat(blockingForeignKeys)
        .as(
            "워크스페이스와 함께 삭제되는 테이블을 참조할 때는 ON DELETE CASCADE나 SET NULL이 필요합니다. 없으면 참조하는 행이 있을 때 워크스페이스 삭제가 실패합니다.")
        .containsExactly("confirmed_memories_created_from_candidate_id_fkey");
  }

  private UUID insertDataOfEveryModule(UUID workspaceId) {
    UUID projectId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM projects WHERE workspace_id = ?", UUID.class, workspaceId);
    UUID taskId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO tasks (id, workspace_id, project_id, title, role)"
            + " VALUES (?, ?, ?, '태스크', 'backend')",
        taskId,
        workspaceId,
        projectId);
    jdbcTemplate.update(
        "INSERT INTO task_updates (id, workspace_id, project_id, task_id, body)"
            + " VALUES (?, ?, ?, ?, '업데이트')",
        UUID.randomUUID(),
        workspaceId,
        projectId,
        taskId);
    UUID signalId = insertSignal(workspaceId, projectId);
    jdbcTemplate.update(
        "INSERT INTO signal_actions (id, workspace_id, signal_id, action_type,"
            + " processed_by_user_id) VALUES (?, ?, ?, 'dismiss', ?)",
        UUID.randomUUID(),
        workspaceId,
        signalId,
        UUID.randomUUID());
    jdbcTemplate.update(
        "INSERT INTO signal_evidence (workspace_id, signal_id, source_ref_id, sort_order)"
            + " VALUES (?, ?, ?, 0)",
        workspaceId,
        signalId,
        UUID.randomUUID());
    // 다른 테스트의 스케줄러가 집어 가지 않도록 완료된 원장으로 저장합니다.
    jdbcTemplate.update(
        """
        INSERT INTO minsu_task_draft_generations (id, workspace_id, task_id, signal_title,
          signal_type, signal_description, signal_evidence, baseline_title, baseline_role,
          baseline_priority, read_deadline_at, apply_cutoff_at, status, completion_reason,
          next_attempt_at)
        VALUES (?, ?, ?, '제목', 'risk', '설명', '[]', '제목', 'backend', 'medium',
          NOW() + INTERVAL '2 minutes', NOW() + INTERVAL '1 minute', 'completed', 'generated', NOW())
        """,
        UUID.randomUUID(),
        workspaceId,
        taskId);
    jdbcTemplate.update(
        """
        INSERT INTO minsu_signal_digest_generations (id, workspace_id, project_id, covered_from,
          covered_to, input_snapshot, summary, status, completion_reason, input_version,
          next_attempt_at)
        VALUES (?, ?, ?, NOW() - INTERVAL '1 day', NOW(), '[]', '요약', 'completed', 'generated', 1,
          NOW())
        """,
        UUID.randomUUID(),
        workspaceId,
        projectId);
    jdbcTemplate.update(
        "INSERT INTO minsu_signal_urgency_evaluations (id, workspace_id, signal_id, input_snapshot,"
            + " urgency, status, next_attempt_at)"
            + " VALUES (?, ?, ?, '{}', 'high', 'evaluated', NOW())",
        UUID.randomUUID(),
        workspaceId,
        signalId);
    UUID candidateId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO memory_candidates (id, workspace_id, candidate_type, title)"
            + " VALUES (?, ?, 'DECISION', '후보')",
        candidateId,
        workspaceId);
    jdbcTemplate.update(
        "INSERT INTO confirmed_memories (id, workspace_id, memory_type, title,"
            + " created_from_candidate_id) VALUES (?, ?, 'DECISION', '메모리', ?)",
        UUID.randomUUID(),
        workspaceId,
        candidateId);
    UUID connectionId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO source_connections (id, workspace_id, source_type, status)"
            + " VALUES (?, ?, 'GITHUB', 'ACTIVE')",
        connectionId,
        workspaceId);
    jdbcTemplate.update(
        "INSERT INTO source_credentials (connection_id, access_token_enc) VALUES (?, ?)",
        connectionId,
        new byte[] {1});
    return connectionId;
  }

  private UUID insertSignal(UUID workspaceId, UUID projectId) {
    UUID signalId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO signals (id, workspace_id, project_id, type, title, description)"
            + " VALUES (?, ?, ?, 'risk', '제목', '본문')",
        signalId,
        workspaceId,
        projectId);
    return signalId;
  }

  /** {@code workspace_id}가 있는 모든 테이블 중 이 워크스페이스의 행이 남아 있는 테이블 이름을 반환합니다. */
  private List<String> tablesHolding(UUID workspaceId) {
    return jdbcTemplate
        .queryForList(
            "SELECT c.table_name FROM information_schema.columns c"
                + " JOIN information_schema.tables t USING (table_schema, table_name)"
                + " WHERE c.table_schema = 'public' AND c.column_name = 'workspace_id'"
                + " AND t.table_type = 'BASE TABLE' ORDER BY c.table_name",
            String.class)
        .stream()
        .filter(table ->
            count("SELECT count(*) FROM " + table + " WHERE workspace_id = ?", workspaceId) > 0)
        .toList();
  }

  private int count(String sql, UUID id) {
    return jdbcTemplate.queryForObject(sql, Integer.class, id);
  }

  private UUID createWorkspace(UUID ownerId, String slug) throws Exception {
    String body =
        mockMvc
            .perform(
                authorized(post("/api/workspaces"), ownerId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"모먼스\",\"slug\":\"" + slug + "\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.slug").value(slug))
            .andReturn()
            .getResponse()
            .getContentAsString();
    return UUID.fromString(body.split("\"id\":\"")[1].split("\"")[0]);
  }

  private ResultActions deleteWorkspace(UUID workspaceId, UUID userId) throws Exception {
    return mockMvc.perform(authorized(delete("/api/workspaces/{id}", workspaceId), userId));
  }

  private MockHttpServletRequestBuilder authorized(
      MockHttpServletRequestBuilder builder, UUID userId) {
    return builder
        .header("Authorization", "Bearer " + accessTokens.issueAccessToken(userId))
        .header("API-Version", "1");
  }

  private UUID user() {
    return userService
        .findOrCreate("workspace-delete-" + UUID.randomUUID() + "@momens.works", "홍길동", null)
        .id();
  }

  private void addMember(UUID workspaceId, UUID userId, String role) {
    jdbcTemplate.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, ?)",
        workspaceId,
        userId,
        role);
  }
}
