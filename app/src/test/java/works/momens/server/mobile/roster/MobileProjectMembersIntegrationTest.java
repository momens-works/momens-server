package works.momens.server.mobile.roster;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.AvatarPreference;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

/** 실제 토큰·DB로 멤버 검색과 정렬을 검증합니다. SQL로 fixture를 구성하며 부분 일치·대소문자 무시·이름 정렬은 기획 확인이 남은 가결정입니다. */
@SpringBootTest
@AutoConfigureMockMvc
class MobileProjectMembersIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenTestFactory accessTokens;
  @Autowired private UserService userService;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("호출자를 맨 앞에 두고 나머지 워크스페이스 멤버를 이름순으로 반환한다")
  void returnsCallerFirstThenWorkspaceMembersSortedByName() throws Exception {
    UserProfile cheolsu = userService.findOrCreate("members-it-cheolsu@momens.works", "김철수", null);
    UserProfile gildongEng =
        userService.findOrCreate(
            "members-it-gildong-eng@momens.works", "Gildong Hong", "https://a/gildong.png");
    UserProfile gildong = userService.findOrCreate("members-it-gildong@momens.works", "홍길동", null);
    UserProfile outsider = userService.findOrCreate("members-it-out@momens.works", "박외부", null);

    UUID workspace = insertWorkspace("members-sorted");
    UUID otherWorkspace = insertWorkspace("members-sorted-other");
    addMember(workspace, cheolsu.id(), "owner");
    addMember(workspace, gildongEng.id(), "member");
    addMember(workspace, gildong.id(), "member");
    addMember(otherWorkspace, outsider.id(), "owner");
    UUID project = insertProject(workspace, cheolsu.id(), "members-project");

    // 이름 오름차순은 단순 문자열 비교라 라틴 문자가 한글보다 앞에 온다.
    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/members", project)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(cheolsu.id()))
                .header("API-Version", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.members.length()").value(3))
        .andExpect(jsonPath("$.members[0].name").value("김철수"))
        .andExpect(jsonPath("$.members[1].name").value("Gildong Hong"))
        .andExpect(jsonPath("$.members[1].avatar_url").value("https://a/gildong.png"))
        .andExpect(jsonPath("$.members[2].name").value("홍길동"))
        .andExpect(jsonPath("$.members[2].avatar_url", nullValue()));
  }

  @Test
  @DisplayName("이니셜을 고른 멤버의 avatar_url은 저장된 사진이 있어도 null로 반환한다")
  void returnsNullAvatarUrlForMemberPreferringInitials() throws Exception {
    UserProfile caller =
        userService.findOrCreate(
            "members-it-initials@momens.works", "김철수", "https://a/cheolsu.png");
    userService.updateProfile(caller.id(), null, null, AvatarPreference.INITIALS);
    UUID workspace = insertWorkspace("members-initials");
    addMember(workspace, caller.id(), "owner");
    UUID project = insertProject(workspace, caller.id(), "members-initials-project");

    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/members", project)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(caller.id()))
                .header("API-Version", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.members[0].avatar_url", nullValue()));
  }

  @Test
  @DisplayName("query는 대소문자를 무시하고 이름으로 멤버를 거른다")
  void filtersMembersByNameIgnoringCase() throws Exception {
    UserProfile cheolsu =
        userService.findOrCreate("members-it-filter-cheolsu@momens.works", "김철수", null);
    UserProfile gildongEng =
        userService.findOrCreate("members-it-filter-gildong@momens.works", "Gildong Hong", null);
    UUID workspace = insertWorkspace("members-filter");
    addMember(workspace, cheolsu.id(), "owner");
    addMember(workspace, gildongEng.id(), "member");
    UUID project = insertProject(workspace, cheolsu.id(), "members-filter-project");

    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/members", project)
                .param("query", "gIlDoNg")
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(cheolsu.id()))
                .header("API-Version", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.members.length()").value(1))
        .andExpect(jsonPath("$.members[0].id").value(gildongEng.id().toString()));
  }

  @Test
  @DisplayName("워크스페이스 멤버가 아니면 403 AUTH_FORBIDDEN으로 응답한다")
  void returnsForbiddenWhenCallerIsNotWorkspaceMember() throws Exception {
    UserProfile gildong =
        userService.findOrCreate("members-it-owner-gildong@momens.works", "홍길동", null);
    UserProfile cheolsu =
        userService.findOrCreate("members-it-stranger-cheolsu@momens.works", "김철수", null);
    UUID workspace = insertWorkspace("members-forbidden");
    addMember(workspace, gildong.id(), "owner");
    UUID project = insertProject(workspace, gildong.id(), "members-forbidden-project");

    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/members", project)
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(cheolsu.id()))
                .header("API-Version", "1"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("AUTH_FORBIDDEN"));
  }

  @Test
  @DisplayName("없는 프로젝트는 404 PROJECT_NOT_FOUND로 응답한다")
  void returnsNotFoundForUnknownProject() throws Exception {
    UserProfile caller = userService.findOrCreate("members-it-404@momens.works", "김철수", null);

    mockMvc
        .perform(
            get("/api/mobile/projects/{projectId}/members", UUID.randomUUID())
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
            get("/api/mobile/projects/{projectId}/members", UUID.randomUUID())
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
}
