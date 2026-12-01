package works.momens.server.web.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

@SpringBootTest
@AutoConfigureMockMvc
class WebMilestoneCreateIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired ObjectMapper mapper;
  @Autowired AccessTokenTestFactory tokens;
  @Autowired UserService userService;

  @Test
  @DisplayName("마일스톤 생성 응답은 저장된 마일스톤의 version을 담는다")
  void createResponseCarriesStoredVersion() throws Exception {
    UserProfile caller =
        userService.findOrCreate("web-it-milestone-create@momens.works", "홍길동", null);
    UUID workspaceId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, '모멘스', 'web-it-milestone-create')",
        workspaceId);
    jdbc.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, 'member')",
        workspaceId,
        caller.id());
    UUID projectId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO projects (id, workspace_id, name, owner_id) VALUES (?, ?, '프로젝트', ?)",
        projectId,
        workspaceId,
        caller.id());

    var response =
        mvc.perform(
                post("/api/projects/{projectId}/milestones", projectId)
                    .header("Authorization", "Bearer " + tokens.issueAccessToken(caller.id()))
                    .header("API-Version", "1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"마일스톤\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.version").isNumber())
            .andReturn()
            .getResponse();

    var json = mapper.readTree(response.getContentAsString());
    Long storedVersion =
        jdbc.queryForObject(
            "SELECT version FROM milestones WHERE id = ?",
            Long.class,
            UUID.fromString(json.get("id").asText()));
    assertThat(json.get("version").asLong()).isEqualTo(storedVersion);
  }
}
