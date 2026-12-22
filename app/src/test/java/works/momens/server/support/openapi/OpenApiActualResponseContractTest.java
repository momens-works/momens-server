package works.momens.server.support.openapi;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

/**
 * 문서(/api/v3/api-docs)와 실제 응답의 계약 대조 테스트.
 *
 * <p>{@code OpenApiRequestExampleTest}는 문서 쪽 스키마만 검사하므로, 문서는 snake_case인데 실제 응답이 camelCase로 어긋나는
 * 드리프트는 잡지 못한다. 여기서는 실제 request/response를 서버가 내보낸 스펙과 openapi-request-validator로 대조해 두 가지를 막는다. 하나는
 * 키 이름 드리프트로, 실제 응답 본문 키가 wire format(snake_case)인지도 직접 확인한다. OpenAPI 스키마는 기본적으로 additional
 * property를 허용하므로, required로 선언되지 않은 optional 필드는 키 이름이 어긋나도 validator를 통과할 수 있기 때문이다. 다른 하나는
 * {@code @JsonInclude(NON_NULL)} 응답 DTO의 nullable 표시 누락으로, 문서는 required인데 실제 응답에서는 키가 빠지는 경우다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OpenApiActualResponseContractTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenTestFactory accessTokens;
  @Autowired private UserService userService;
  @Autowired private ObjectMapper runtimeObjectMapper;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("런타임 Jackson은 @JsonInclude가 없는 null 필드도 키로 내보낸다")
  void runtimeSerializesNullFieldsWithoutJsonInclude() {
    // 응답 required 생성(ResponseRequiredModelResolver)이 기본 포함 규칙을 ALWAYS로 가정하므로 그 가정을 고정한다.
    assertThat(runtimeObjectMapper.writeValueAsString(new NullableValue(null)))
        .isEqualTo("{\"value\":null}");
  }

  private record NullableValue(String value) {}

  @Test
  @DisplayName("/api/me 조회 응답은 문서화된 계약과 일치하고 키가 snake_case다")
  void meResponseMatchesDocumentedContract() throws Exception {
    OpenApiInteractionValidator validator = validatorFromLiveSpec();
    UserProfile user =
        userService.findOrCreate(
            "contract-it@momens.works", "홍길동", "https://cdn.momens.works/avatars/abc.png");
    String token = accessTokens.issueAccessToken(user.id());

    String body =
        mockMvc
            .perform(
                get("/api/me")
                    .header("Authorization", "Bearer " + token)
                    .header("API-Version", "1"))
            .andExpect(status().isOk())
            .andExpect(openApi().isValid(validator))
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertActualKeysAreSnakeCase(body);
  }

  @Test
  @DisplayName("/api/me 수정 요청과 응답은 문서화된 계약과 일치하고 응답 키가 snake_case다")
  void updateMeRequestAndResponseMatchDocumentedContract() throws Exception {
    OpenApiInteractionValidator validator = validatorFromLiveSpec();
    UserProfile user = userService.findOrCreate("contract-patch-it@momens.works", "홍길동", null);
    String token = accessTokens.issueAccessToken(user.id());

    String body =
        mockMvc
            .perform(
                patch("/api/me")
                    .header("Authorization", "Bearer " + token)
                    .header("API-Version", "1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"김철수\",\"job_role\":\"Designer\"}"))
            .andExpect(status().isOk())
            .andExpect(openApi().isValid(validator))
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertActualKeysAreSnakeCase(body);
  }

  /**
   * bootstrap의 {@code me}는 중첩 record라 springdoc이 {@code /api/me}의 {@code user.MeResponse}와 같은 단순
   * 클래스명 {@code MeResponse}로 스키마를 만들어 충돌했다({@code @Schema(name)}로 분리해 고쳤다). 충돌이 재발하면 문서의 bootstrap
   * {@code me}가 {@code {"user": ...}} shape를 참조하게 되어 실제 응답과 어긋난다. 실제 응답 검증과 함께, 문서의 bootstrap
   * {@code me} 스키마가 실제와 같은 shape인지 직접 확인해 이 회귀를 막는다.
   */
  @Test
  @DisplayName("bootstrap 응답은 문서화된 계약과 일치하고 문서의 me 스키마는 user로 감싸지 않는다")
  void bootstrapResponseMatchesDocumentedContract() throws Exception {
    String spec = fetchApiDocs();
    OpenApiInteractionValidator validator =
        OpenApiInteractionValidator.createForInlineApiSpecification(spec).build();
    UserProfile user = userService.findOrCreate("bootstrap-contract-it@momens.works", "홍길동", null);
    String token = accessTokens.issueAccessToken(user.id());

    String body =
        mockMvc
            .perform(
                get("/api/mobile/bootstrap")
                    .header("Authorization", "Bearer " + token)
                    .header("API-Version", "1"))
            .andExpect(status().isOk())
            .andExpect(openApi().isValid(validator))
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertActualKeysAreSnakeCase(body);
    assertThat(new ObjectMapper().readTree(body).path("me").path("email").asString())
        .isEqualTo("bootstrap-contract-it@momens.works");

    JsonNode schemas = new ObjectMapper().readTree(spec).path("components").path("schemas");
    String meSchemaName =
        schemas
            .path("BootstrapResponse")
            .path("properties")
            .path("me")
            .path("$ref")
            .asString()
            .substring("#/components/schemas/".length());
    List<String> meProperties = new ArrayList<>();
    schemas
        .path(meSchemaName)
        .path("properties")
        .properties()
        .forEach(e -> meProperties.add(e.getKey()));
    assertThat(meProperties)
        .as("documented bootstrap me must match the actual shape, not the /api/me MeResponse")
        .contains("id", "email", "name", "avatar_url")
        .doesNotContain("user");
  }

  /**
   * {@code @JsonInclude(NON_NULL)} 응답 DTO는 nullable 표시가 있는 property만 optional로 문서화되므로, null이 될 수 있는
   * 필드에 표시를 빠뜨리면 문서는 required인데 실제 응답에서는 키가 빠진다. NOT NULL 컬럼만 채운 데이터로 이런 DTO를 반환하는 조회 엔드포인트를 호출해
   * 대조한다. 배열이 비면 원소 스키마는 검사되지 않으므로, 검사할 원소가 응답에 있는지도 함께 확인한다.
   */
  @Test
  @DisplayName("nullable 컬럼이 비어 있는 NON_NULL 응답 DTO는 문서화된 계약과 일치한다")
  void nonNullResponsesWithNullColumnsMatchDocumentedContract() throws Exception {
    OpenApiInteractionValidator validator = validatorFromLiveSpec();
    UserProfile user = userService.findOrCreate("non-null-contract-it@momens.works", "홍길동", null);
    UUID workspaceId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, '모멘스', ?)",
        workspaceId,
        "non-null-contract-" + workspaceId);
    jdbcTemplate.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, 'owner')",
        workspaceId,
        user.id());
    UUID projectId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO projects (id, workspace_id, name, owner_id) VALUES (?, ?, '프로젝트', ?)",
        projectId,
        workspaceId,
        user.id());
    UUID milestoneId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO milestones (id, project_id, name) VALUES (?, ?, '마일스톤')",
        milestoneId,
        projectId);
    UUID taskId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO tasks (id, workspace_id, project_id, title, status) VALUES (?, ?, ?, '태스크', 'todo')",
        taskId,
        workspaceId,
        projectId);
    jdbcTemplate.update(
        "INSERT INTO task_updates (id, workspace_id, project_id, task_id, body) VALUES (?, ?, ?, ?, '업데이트')",
        UUID.randomUUID(),
        workspaceId,
        projectId,
        taskId);
    jdbcTemplate.update(
        "INSERT INTO blockers (id, workspace_id, description, blocked_entity_type, blocked_entity_id, milestone_id) VALUES (?, ?, '차단', 'milestone', ?, ?)",
        UUID.randomUUID(),
        workspaceId,
        milestoneId,
        milestoneId);
    jdbcTemplate.update(
        "INSERT INTO memory_candidates (id, workspace_id, candidate_type, title) VALUES (?, ?, 'DECISION', '후보')",
        UUID.randomUUID(),
        workspaceId);
    UUID memoryId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO confirmed_memories (id, workspace_id, memory_type, title) VALUES (?, ?, 'DECISION', '결정')",
        memoryId,
        workspaceId);
    UUID sourceRefId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO source_refs (id, workspace_id, source_type, source_object_type, source_object_id) VALUES (?, ?, 'NOTION', 'PAGE', 'non-null-contract-page')",
        sourceRefId,
        workspaceId);
    link(workspaceId, taskId, "MEMORY", memoryId);
    link(workspaceId, taskId, "SOURCE_OBJECT", sourceRefId);
    jdbcTemplate.update(
        "INSERT INTO source_connections (id, workspace_id, source_type, status) VALUES (?, ?, 'GITHUB', 'ACTIVE')",
        UUID.randomUUID(),
        workspaceId);
    jdbcTemplate.update(
        "INSERT INTO workspace_invitations (id, workspace_id, email, role, token_hash, expires_at) VALUES (?, ?, 'invitee@momens.works', 'member', 'non-null-contract-token', NOW() + INTERVAL '7 days')",
        UUID.randomUUID(),
        workspaceId);
    String token = accessTokens.issueAccessToken(user.id());

    Map<String, List<String>> elementsByPath =
        Map.of(
            "/api/workspaces/" + workspaceId + "/snapshot",
            List.of(
                "$.workspace",
                "$.members[0]",
                "$.projects[0]",
                "$.milestones[0]",
                "$.tasks[0]",
                "$.blockers[0]",
                "$.memory_candidates[0]",
                "$.memories[0]",
                "$.task_contexts[0].memories[0]",
                "$.task_contexts[0].source_refs[0]"),
            "/api/tasks/" + taskId,
            List.of("$.id"),
            "/api/tasks/" + taskId + "/context",
            List.of("$.memories[0]", "$.source_refs[0]"),
            "/api/tasks/" + taskId + "/updates",
            List.of("$.updates[0]"),
            "/api/workspaces/" + workspaceId + "/source-connections",
            List.of("$.source_connections[0]"),
            "/api/workspaces/" + workspaceId + "/invitations",
            List.of("$.invitations[0]"));
    for (Map.Entry<String, List<String>> entry : elementsByPath.entrySet()) {
      ResultActions result =
          mockMvc
              .perform(
                  get(entry.getKey())
                      .header("Authorization", "Bearer " + token)
                      .header("API-Version", "1"))
              .andExpect(status().isOk())
              .andExpect(openApi().isValid(validator));
      for (String element : entry.getValue()) {
        result.andExpect(jsonPath(element).exists());
      }
    }
  }

  private void link(UUID workspaceId, UUID taskId, String toEntityType, UUID toEntityId) {
    jdbcTemplate.update(
        "INSERT INTO entity_relations (id, workspace_id, from_entity_type, from_entity_id, relation_type, to_entity_type, to_entity_id) VALUES (?, ?, 'TASK', ?, 'LINKED_TO', ?, ?)",
        UUID.randomUUID(),
        workspaceId,
        taskId,
        toEntityType,
        toEntityId);
  }

  /** 서버가 실제로 내보내는 스펙과 대조해야 하므로, 고정 파일이 아니라 /api/v3/api-docs에서 스펙을 가져온다. */
  private OpenApiInteractionValidator validatorFromLiveSpec() throws Exception {
    return OpenApiInteractionValidator.createForInlineApiSpecification(fetchApiDocs()).build();
  }

  private String fetchApiDocs() throws Exception {
    return mockMvc
        .perform(get("/api/v3/api-docs"))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private void assertActualKeysAreSnakeCase(String body) {
    List<String> offenders = new ArrayList<>();
    collectCamelCaseKeys("$", new ObjectMapper().readTree(body), offenders);
    assertThat(offenders)
        .as("actual response keys must be snake_case to match the documented wire format")
        .isEmpty();
  }

  private void collectCamelCaseKeys(String path, JsonNode node, List<String> offenders) {
    for (Map.Entry<String, JsonNode> field : node.properties()) {
      if (field.getKey().chars().anyMatch(Character::isUpperCase)) {
        offenders.add(path + "." + field.getKey());
      }
      collectCamelCaseKeys(path + "." + field.getKey(), field.getValue(), offenders);
    }
    if (node.isArray()) {
      for (JsonNode element : node) {
        collectCamelCaseKeys(path + "[]", element, offenders);
      }
    }
  }
}
