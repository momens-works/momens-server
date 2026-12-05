package works.momens.server.web.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

@SpringBootTest
@AutoConfigureMockMvc
class WebMilestoneCreateIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private AccessTokenTestFactory accessTokens;
  @Autowired private UserService userService;

  @Test
  @DisplayName("마일스톤 생성 응답은 저장된 마일스톤의 version을 담는다")
  void createResponseCarriesStoredVersion() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-it-milestone-create@momens.works", "홍길동", null);
    UUID workspaceId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, '모멘스', 'web-it-milestone-create')",
        workspaceId);
    jdbcTemplate.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, 'member')",
        workspaceId,
        caller.id());
    UUID projectId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO projects (id, workspace_id, name, owner_id) VALUES (?, ?, '프로젝트', ?)",
        projectId,
        workspaceId,
        caller.id());

    String body =
        mockMvc
            .perform(
                post("/api/projects/{projectId}/milestones", projectId)
                    .header("Authorization", "Bearer " + accessTokens.issueAccessToken(caller.id()))
                    .header("API-Version", "1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"마일스톤\"}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

    UUID milestoneId = UUID.fromString(JsonPath.read(body, "$.id"));
    Long storedVersion =
        jdbcTemplate.queryForObject(
            "SELECT version FROM milestones WHERE id = ?", Long.class, milestoneId);
    assertThat(JsonPath.<Number>read(body, "$.version").longValue()).isEqualTo(storedVersion);
  }
}
