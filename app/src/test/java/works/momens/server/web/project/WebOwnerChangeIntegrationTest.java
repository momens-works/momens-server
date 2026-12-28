package works.momens.server.web.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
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
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;

@SpringBootTest
@AutoConfigureMockMvc
class WebOwnerChangeIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final String PROJECT = "project";
  private static final String MILESTONE = "milestone";

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenTestFactory accessTokens;

  private UUID workspaceId;
  private UUID admin;
  private UUID member;
  private UUID departed;
  private UUID projectId;
  private UUID milestoneId;

  @BeforeEach
  void setUp() {
    workspaceId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, '모멘스', ?)",
        workspaceId,
        "owner-change-" + workspaceId);
    admin = insertUser();
    member = insertUser();
    departed = insertUser();
    join(admin, "admin");
    join(member, "member");
    projectId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO projects (id, workspace_id, name, owner_id) VALUES (?, ?, '프로젝트', ?)",
        projectId,
        workspaceId,
        departed);
    jdbc.update(
        "INSERT INTO project_owners (project_id, owner_user_id) VALUES (?, ?)",
        projectId,
        departed);
    milestoneId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO milestones (id, project_id, name) VALUES (?, ?, '마일스톤')",
        milestoneId,
        projectId);
    jdbc.update(
        "INSERT INTO milestone_owners (milestone_id, owner_user_id) VALUES (?, ?)",
        milestoneId,
        departed);
  }

  @Test
  @DisplayName("소유자가 워크스페이스를 떠난 프로젝트의 소유자를 교체하고 첫 번째 사용자를 owner_id로 저장한다")
  void replacesDepartedProjectOwner() throws Exception {
    Instant before = updatedAt(PROJECT);

    change(PROJECT, admin, owners(member, admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.owner_id").value(member.toString()))
        .andExpect(
            jsonPath("$.owner_user_ids", containsInAnyOrder(member.toString(), admin.toString())));

    assertThat(ownersOf(PROJECT)).containsExactlyInAnyOrder(member, admin);
    assertThat(projectOwnerId()).isEqualTo(member);
    assertThat(updatedAt(PROJECT)).isAfter(before);
  }

  @Test
  @DisplayName("소유자가 워크스페이스를 떠난 마일스톤의 소유자를 member 권한으로 교체하고 version을 올린다")
  void replacesDepartedMilestoneOwner() throws Exception {
    Instant before = updatedAt(MILESTONE);

    change(MILESTONE, member, owners(admin, member))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.owner_user_ids", containsInAnyOrder(admin.toString(), member.toString())))
        .andExpect(jsonPath("$.version").value(1));

    assertThat(ownersOf(MILESTONE)).containsExactlyInAnyOrder(admin, member);
    assertThat(milestoneVersion()).isEqualTo(1);
    assertThat(updatedAt(MILESTONE)).isAfter(before);
  }

  @Test
  @DisplayName("소유자 목록이 같아도 첫 번째 사용자가 바뀌면 프로젝트의 owner_id를 바꾼다")
  void changesPrimaryOwnerWithinSameList() throws Exception {
    change(PROJECT, admin, owners(admin, member)).andExpect(status().isOk());

    change(PROJECT, admin, owners(member, admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.owner_id").value(member.toString()));

    assertThat(projectOwnerId()).isEqualTo(member);
    assertThat(ownersOf(PROJECT)).containsExactlyInAnyOrder(admin, member);
  }

  @Test
  @DisplayName("응답으로 받은 소유자 목록을 그대로 다시 보내면 owner_id와 수정 시각을 바꾸지 않는다")
  void resendingReturnedOwnersKeepsPrimaryOwner() throws Exception {
    change(PROJECT, admin, owners(admin, member)).andExpect(status().isOk());
    UUID added = insertUser();
    join(added, "member");

    // 나중에 추가한 소유자는 생성 시각이 늦어, owner_id를 앞에 두지 않으면 목록의 마지막에 옵니다.
    String body =
        change(PROJECT, admin, owners(added, admin, member))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.owner_user_ids[0]").value(added.toString()))
            .andReturn()
            .getResponse()
            .getContentAsString();
    Instant before = updatedAt(PROJECT);
    List<String> returned = JsonPath.read(body, "$.owner_user_ids");

    change(PROJECT, admin, owners(returned.stream().map(UUID::fromString).toArray(UUID[]::new)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.owner_id").value(added.toString()));

    assertThat(projectOwnerId()).isEqualTo(added);
    assertThat(updatedAt(PROJECT)).isEqualTo(before);
  }

  @ParameterizedTest
  @ValueSource(strings = {PROJECT, MILESTONE})
  @DisplayName("같은 소유자 목록을 다시 보내면 수정 시각과 마일스톤의 version을 바꾸지 않는다")
  void unchangedOwnersKeepUpdatedAt(String type) throws Exception {
    change(type, admin, owners(admin, member)).andExpect(status().isOk());
    Instant before = updatedAt(type);
    Long versionBefore = milestoneVersion();

    change(type, admin, owners(admin, member)).andExpect(status().isOk());

    assertThat(updatedAt(type)).isEqualTo(before);
    assertThat(milestoneVersion()).isEqualTo(versionBefore);
  }

  @ParameterizedTest
  @ValueSource(strings = {PROJECT, MILESTONE})
  @DisplayName("멤버가 아닌 사용자가 목록에 있으면 기존 소유자여도 400으로 거부하고 소유자를 바꾸지 않는다")
  void rejectsNonMemberOwner(String type) throws Exception {
    change(type, admin, owners(admin, departed))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("owner_user_ids"));

    assertThat(ownersOf(type)).containsExactly(departed);
  }

  @ParameterizedTest
  @ValueSource(strings = {PROJECT, MILESTONE})
  @DisplayName("소유자 목록이 없거나 비었거나 null이나 중복이 있으면 400으로 거부하고 소유자를 바꾸지 않는다")
  void rejectsInvalidOwnerList(String type) throws Exception {
    List<String> bodies =
        List.of(
            "{}",
            "{\"owner_user_ids\":null}",
            "{\"owner_user_ids\":[]}",
            "{\"owner_user_ids\":[null]}",
            owners(admin, admin));
    for (String body : bodies) {
      change(type, admin, body)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
    }

    assertThat(ownersOf(type)).containsExactly(departed);
  }

  @Test
  @DisplayName("프로젝트 소유자는 member 권한으로 바꿀 수 없다")
  void memberCannotChangeProjectOwners() throws Exception {
    change(PROJECT, member, owners(member))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.details.required_role").value("admin"));

    assertThat(ownersOf(PROJECT)).containsExactly(departed);
  }

  @ParameterizedTest
  @ValueSource(strings = {PROJECT, MILESTONE})
  @DisplayName("워크스페이스 멤버가 아니면 403으로 거부한다")
  void nonMemberCannotChangeOwners(String type) throws Exception {
    change(type, departed, owners(admin)).andExpect(status().isForbidden());

    assertThat(ownersOf(type)).containsExactly(departed);
  }

  @Test
  @DisplayName("이전 version으로 마일스톤 소유자를 바꾸면 409로 거부한다")
  void rejectsStaleMilestoneVersion() throws Exception {
    change(MILESTONE, member, owners(member)).andExpect(status().isOk());

    change(MILESTONE, member, "{\"owner_user_ids\":[\"%s\"],\"version\":0}".formatted(admin))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("COMMON_CONCURRENT_MODIFICATION"));

    assertThat(ownersOf(MILESTONE)).containsExactly(member);
  }

  @Test
  @DisplayName("삭제된 프로젝트와 그 마일스톤의 소유자를 바꾸면 404로 응답한다")
  void deletedProjectIsNotFound() throws Exception {
    jdbc.update("UPDATE projects SET deleted_at = NOW() WHERE id = ?", projectId);

    change(PROJECT, admin, owners(admin))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("PROJECT_NOT_FOUND"));
    change(MILESTONE, admin, owners(admin))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));
  }

  private ResultActions change(String type, UUID userId, String body) throws Exception {
    return mockMvc.perform(
        patch("/api/" + type + "s/{id}/owners", idOf(type))
            .header("Authorization", "Bearer " + accessTokens.issueAccessToken(userId))
            .header("API-Version", "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static String owners(UUID... userIds) {
    return Arrays.stream(userIds)
        .map(id -> "\"" + id + "\"")
        .collect(Collectors.joining(",", "{\"owner_user_ids\":[", "]}"));
  }

  private UUID idOf(String type) {
    return type.equals(PROJECT) ? projectId : milestoneId;
  }

  private List<UUID> ownersOf(String type) {
    return jdbc.queryForList(
        "SELECT owner_user_id FROM %s_owners WHERE %s_id = ?".formatted(type, type),
        UUID.class,
        idOf(type));
  }

  private Instant updatedAt(String type) {
    return jdbc.queryForObject(
        "SELECT updated_at FROM %ss WHERE id = ?".formatted(type),
        (rs, row) -> rs.getTimestamp(1).toInstant(),
        idOf(type));
  }

  private UUID projectOwnerId() {
    return jdbc.queryForObject("SELECT owner_id FROM projects WHERE id = ?", UUID.class, projectId);
  }

  private Long milestoneVersion() {
    return jdbc.queryForObject(
        "SELECT version FROM milestones WHERE id = ?", Long.class, milestoneId);
  }

  private UUID insertUser() {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO users (id, email, name) VALUES (?, ?, '홍길동')", id, id + "@momens.works");
    return id;
  }

  private void join(UUID userId, String role) {
    jdbc.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, ?)",
        workspaceId,
        userId,
        role);
  }
}
