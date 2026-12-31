package works.momens.server.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Date;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.mcp.grant.CreateMcpGrantCommand;
import works.momens.server.mcp.grant.McpGrantWriter;
import works.momens.server.mcp.grant.McpScope;
import works.momens.server.mcp.transport.McpAuthenticationContext;
import works.momens.server.mcp.transport.McpToolCatalog;
import works.momens.server.mcp.transport.McpToolDefinition;
import works.momens.server.mcp.transport.McpToolExecutor;

@SpringBootTest
@Transactional
class McpProjectWriteToolsIntegrationTest extends AbstractPostgresIntegrationTest {
  @Autowired JdbcTemplate jdbc;
  @Autowired ObjectMapper mapper;
  @Autowired McpToolExecutor tools;
  @Autowired McpToolCatalog catalog;
  @Autowired McpGrantWriter grants;
  private final UUID workspaceId = UUID.randomUUID();
  private McpAuthenticationContext admin;

  @BeforeEach
  void seed() {
    workspace(workspaceId);
    admin = connect(workspaceId, "admin", allScopes());
  }

  @Test
  @DisplayName("만든 프로젝트는 목록에 나오고 태스크와 마일스톤을 만들 수 있다")
  void createdProjectIsListedAndAcceptsTasksAndMilestones() {
    assertThat(text(call("create_project", args().put("name", "출시 준비"), admin)))
        .startsWith("Created project PRJ-");

    Map<String, Object> saved = project();
    assertThat(saved)
        .containsEntry("name", "출시 준비")
        .containsEntry("status", "active")
        .containsEntry("health_status", "open")
        .containsEntry("owner_id", admin.userId());
    assertThat(text(call("list_projects", args(), admin))).contains("출시 준비 [active]");
    String label = saved.get("label").toString();
    assertThat(text(call("create_task", args().put("project", label).put("title", "태스크"), admin)))
        .startsWith("Created MOM-");
    assertThat(
            text(call("create_milestone", args().put("project", label).put("name", "베타"), admin)))
        .startsWith("Created milestone 베타");
  }

  @Test
  @DisplayName("전달한 필드만 바꾸고, 프로젝트를 보관했다가 다시 활성화할 수 있다")
  void updatesOnlyGivenFieldsAndArchivesAndRestores() {
    call(
        "create_project",
        args()
            .put("name", "출시 준비")
            .put("description", "설명")
            .put("summary", "요약")
            .put("target_date", "2027-01-31"),
        admin);

    text(call("update_project", update().put("name", "정식 출시").put("summary", ""), admin));
    assertThat(project())
        .containsEntry("name", "정식 출시")
        .containsEntry("description", "설명")
        .containsEntry("summary", null)
        .containsEntry("target_date", Date.valueOf("2027-01-31"));

    assertThat(text(call("update_project", update().put("status", "archived"), admin)))
        .contains("status: archived");
    assertThat(text(call("list_projects", args(), admin))).contains("정식 출시 [archived]");
    assertThat(text(call("update_project", update().put("status", "active"), admin)))
        .contains("status: active");
  }

  @Test
  @DisplayName("값이 그대로인 수정은 updated_at을 바꾸지 않는다")
  void unchangedUpdateKeepsUpdatedAt() {
    call("create_project", args().put("name", "출시 준비"), admin);
    Object before = project().get("updated_at");

    text(call("update_project", update().put("name", "출시 준비"), admin));

    assertThat(project()).containsEntry("updated_at", before);
  }

  @Test
  @DisplayName("멤버의 요청과 다른 워크스페이스의 프로젝트에 대한 요청은 거부하고 바꾸지 않는다")
  void rejectsMembersAndOtherWorkspaces() {
    call("create_project", args().put("name", "출시 준비"), admin);
    McpAuthenticationContext member = connect(workspaceId, "member", allScopes());
    UUID otherWorkspaceId = UUID.randomUUID();
    workspace(otherWorkspaceId);
    McpAuthenticationContext outsider = connect(otherWorkspaceId, "owner", allScopes());

    assertThat(error(call("create_project", args().put("name", "멤버가 만든 프로젝트"), member)))
        .contains("admins and owners");
    assertThat(error(call("update_project", update().put("name", "변경"), member)))
        .contains("admins and owners");
    assertThat(error(call("update_project", update().put("name", "변경"), outsider)))
        .startsWith("No project");
    assertThat(project()).containsEntry("name", "출시 준비");
  }

  @Test
  @DisplayName("mcp:projects:write가 없는 연결에는 도구가 보이지 않고 호출해도 거부한다")
  void connectionWithoutScopeCannotSeeOrCallTools() {
    Set<String> scopes =
        allScopes().stream()
            .filter(scope -> !scope.equals("mcp:projects:write"))
            .collect(Collectors.toSet());
    McpAuthenticationContext existing = connect(workspaceId, "owner", scopes);

    assertThat(catalog.list(existing))
        .extracting(McpToolDefinition::name)
        .contains("list_projects", "create_task", "update_milestone")
        .doesNotContain("create_project", "update_project");
    assertThat(error(call("create_project", args().put("name", "거부"), existing)))
        .isEqualTo("You don't have access to this tool.");
    assertThat(error(call("update_project", args().put("project", "거부"), existing)))
        .isEqualTo("You don't have access to this tool.");
  }

  private static Set<String> allScopes() {
    return Arrays.stream(McpScope.values()).map(McpScope::value).collect(Collectors.toSet());
  }

  private void workspace(UUID id) {
    jdbc.update("INSERT INTO workspaces(id,name,slug) VALUES (?,'Workspace',?)", id, id.toString());
  }

  private McpAuthenticationContext connect(UUID workspace, String role, Set<String> scopes) {
    UUID userId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO users(id,email,name) VALUES (?,?,'홍길동')", userId, userId + "@example.com");
    jdbc.update(
        "INSERT INTO workspace_members(workspace_id,user_id,role) VALUES (?,?,?)",
        workspace,
        userId,
        role);
    var grant = grants.create(new CreateMcpGrantCommand(userId, "client", workspace, scopes));
    return new McpAuthenticationContext(grant.id(), userId, "client", workspace, scopes);
  }

  private Map<String, Object> project() {
    return jdbc.queryForMap("SELECT * FROM projects WHERE workspace_id=?", workspaceId);
  }

  private ObjectNode args() {
    return mapper.createObjectNode();
  }

  private ObjectNode update() {
    return args().put("project", project().get("id").toString());
  }

  private JsonNode call(String tool, JsonNode args, McpAuthenticationContext context) {
    return tools.call(tool, args, context).orElseThrow();
  }

  private String text(JsonNode result) {
    assertThat(result.path("isError").asBoolean()).as(result.toString()).isFalse();
    return result.path("content").get(0).path("text").asText();
  }

  private String error(JsonNode result) {
    assertThat(result.path("isError").asBoolean()).isTrue();
    return result.path("content").get(0).path("text").asText();
  }
}
