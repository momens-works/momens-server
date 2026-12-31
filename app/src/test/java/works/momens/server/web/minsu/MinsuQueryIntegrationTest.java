package works.momens.server.web.minsu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.minsu.MinsuLlmTestFixture;
import works.momens.server.user.UserService;

@SpringBootTest(
    properties = {"momens.minsu.query.answer-enabled=true", "momens.minsu.llm.google.project=test"})
@AutoConfigureMockMvc
@Import(MinsuLlmTestFixture.Config.class)
class MinsuQueryIntegrationTest extends AbstractPostgresIntegrationTest {
  private static final HttpServer retrieval = startRetrieval();
  private static volatile String requestBody;
  private static volatile String requestQuery;
  private static volatile String response;
  private static volatile int responseStatus;
  private final UUID workspace = UUID.randomUUID();
  private final UUID ref = UUID.randomUUID();
  private final UUID connection = UUID.randomUUID();
  private UUID member;
  @Autowired private MockMvc mvc;
  @Autowired private AccessTokenTestFactory tokens;
  @Autowired private UserService users;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private MinsuLlmTestFixture llm;

  @DynamicPropertySource
  static void configureRetrieval(DynamicPropertyRegistry registry) {
    registry.add(
        "momens.minsu.query.retrieval-url",
        () -> "http://127.0.0.1:" + retrieval.getAddress().getPort());
  }

  private static HttpServer startRetrieval() {
    try {
      HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext(
          "/internal/v1/search",
          exchange -> {
            try (exchange) {
              requestQuery = exchange.getRequestURI().getQuery();
              requestBody =
                  new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
              byte[] body = response.getBytes(StandardCharsets.UTF_8);
              exchange.getResponseHeaders().set("Content-Type", "application/json");
              exchange.sendResponseHeaders(responseStatus, body.length);
              exchange.getResponseBody().write(body);
            }
          });
      server.start();
      return server;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @AfterAll
  static void closeRetrieval() {
    retrieval.stop(0);
  }

  @BeforeEach
  void prepareWorkspace() {
    member = users.findOrCreate("minsu-query@momens.works", "김민수", null).id();
    jdbc.update(
        "INSERT INTO workspaces(id,name,slug) VALUES (?, '워크스페이스', ?)",
        workspace,
        "minsu-" + workspace);
    jdbc.update(
        "INSERT INTO workspace_members(workspace_id,user_id,role) VALUES (?,?,'member')",
        workspace,
        member);
    jdbc.update(
        """
        INSERT INTO source_connections(id,workspace_id,source_type,status,metadata)
        VALUES (?,?,'NOTION','ACTIVE','{"share_with_workspace":true}'::jsonb)
        """,
        connection,
        workspace);
    jdbc.update(
        """
        INSERT INTO source_refs(id,workspace_id,source_connection_id,source_type,source_object_type,source_object_id,visibility,title)
        VALUES (?,?,?,'NOTION','PAGE','p1','WORKSPACE','출시')
        """,
        ref,
        workspace,
        connection);
    requestBody = null;
    responseStatus = 200;
    response =
        """
        {"workspaceId":"%s","query":"출시","results":[{"documentId":"%s",
         "resultType":"SEARCH_RESULT_TYPE_SOURCE_EVIDENCE","title":"출시","score":0.73,
         "scoreBreakdown":{"keywordScore":1},"evidenceIds":["%s"],"evidence":[{"sourceRefId":"%s",
         "sourceType":"SOURCE_TYPE_NOTION","sourceUrl":"https://example.com/p1",
         "visibility":"VISIBILITY_WORKSPACE","snippet":"화요일 출시","authorEmail":"private@example.com"}]}]}
        """
            .formatted(workspace, UUID.randomUUID(), ref, ref);
    llm.respondWithAnswer("화요일입니다. [1]");
  }

  @Test
  @DisplayName("멤버의 질문을 권한과 함께 전송하고 허용된 근거와 답변을 반환한다")
  void queriesWithAuthenticatedIdentity() throws Exception {
    mvc.perform(
            authorized(member)
                .content(
                    """
                    {"query":"출시","top_k":3,"user_id":"attacker","permission_context":{"allowed_visibility":["VISIBILITY_PRIVATE"]}}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.answer").value("화요일입니다. [1]"))
        .andExpect(jsonPath("$.results[0].result_type").value("SOURCE_EVIDENCE"))
        .andExpect(jsonPath("$.results[0].evidence[0].source_ref_id").value(ref.toString()))
        .andExpect(jsonPath("$.evidence[0].source_type").value("NOTION"))
        .andExpect(jsonPath("$.evidence[0].author_email").doesNotExist());
    assertThat(requestQuery).isEqualTo("includeEvidenceIds=true");
    JsonNode body = new ObjectMapper().readTree(requestBody);
    assertThat(body.path("topK").asInt()).isEqualTo(3);
    assertThat(body.path("workspaceId").asString()).isEqualTo(workspace.toString());
    assertThat(body.path("userId").asString()).isEqualTo(member.toString());
    JsonNode permissions = body.path("permissionContext");
    assertThat(permissions.path("workspaceId").asString()).isEqualTo(workspace.toString());
    assertThat(permissions.path("userId").asString()).isEqualTo(member.toString());
    assertThat(permissions.path("allowedVisibility").toString())
        .isEqualTo("[\"VISIBILITY_PUBLIC\",\"VISIBILITY_WORKSPACE\"]");
    assertThat(permissions.has("allowedPermissionKeys")).isFalse();
    assertThat(permissions.has("allowedSourceRefIds")).isFalse();
  }

  @Test
  @DisplayName("메모리의 여섯 번째 근거가 철회되면 상위 다섯 건과 제목, 요약도 제외한다")
  void checksUndisplayedMemoryEvidence() throws Exception {
    UUID oldest = prepareMemory();
    mvc.perform(authorized(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].evidence.length()").value(5))
        .andExpect(jsonPath("$.results[0].evidence_ids").doesNotExist())
        .andExpect(jsonPath("$.answer").value("화요일입니다. [1]"));

    jdbc.update("UPDATE source_refs SET deleted_at=now() WHERE id=?", oldest);
    assertNoEvidence();
    jdbc.update("UPDATE source_refs SET deleted_at=NULL WHERE id=?", oldest);
    jdbc.update(
        "UPDATE confirmed_memories SET status='INVALIDATED' WHERE workspace_id=?", workspace);
    assertNoEvidence();
  }

  @Test
  @DisplayName("모델 호출 중 표시되지 않은 근거의 공개 범위가 바뀌면 답변까지 폐기한다")
  void rechecksUndisplayedEvidence() throws Exception {
    UUID oldest = prepareMemory();
    llm.respondWithAnswer(
        "화요일 [1]",
        () -> jdbc.update("UPDATE source_refs SET visibility='PRIVATE' WHERE id=?", oldest));
    assertNoEvidence();
  }

  @Test
  @DisplayName("검색 색인에서 누락된 메모리 근거가 있으면 결과를 제외한다")
  void rejectsIncompleteMemoryMapping() throws Exception {
    UUID oldest = prepareMemory();
    response = response.replace(",\"" + oldest + "\"", "");
    assertNoEvidence();
  }

  @Test
  @DisplayName("태스크의 표시 목록 밖에 있는 근거와 전체 ID 누락도 검사한다")
  void requiresCompleteTaskEvidence() throws Exception {
    String task =
        response
            .replace("\"documentId\"", "\"taskId\":\"" + UUID.randomUUID() + "\",\"documentId\"")
            .replace("SEARCH_RESULT_TYPE_SOURCE_EVIDENCE", "SEARCH_RESULT_TYPE_TASK");
    String ids = "\"evidenceIds\":[\"" + ref + "\"]";
    response = task.replace(ids, "\"evidenceIds\":[\"" + ref + "\",\"" + UUID.randomUUID() + "\"]");
    assertNoEvidence();
    response = task.replace(ids + ",", "");
    assertNoEvidence();
  }

  private UUID prepareMemory() {
    UUID memory = UUID.randomUUID();
    List<UUID> ids = new ArrayList<>();
    List<String> evidence = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      UUID id = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO source_refs(id,workspace_id,source_connection_id,source_type,source_object_type,source_object_id,visibility,source_created_at)
          VALUES (?,?,?,'NOTION','PAGE',?,'WORKSPACE',now() - ? * interval '1 day')
          """,
          id,
          workspace,
          connection,
          "page-" + i,
          i);
      ids.add(id);
      if (i < 5) {
        evidence.add(
            """
            {"sourceRefId":"%s","visibility":"VISIBILITY_WORKSPACE","snippet":"화요일 출시"}
            """
                .formatted(id));
      }
    }
    jdbc.update(
        """
        INSERT INTO confirmed_memories(id,workspace_id,memory_type,title,source_ref_ids)
        VALUES (?,?,'DECISION','출시',?::uuid[])
        """,
        memory,
        workspace,
        ids.toArray(UUID[]::new));
    response =
        """
        {"workspaceId":"%s","query":"출시","results":[{"documentId":"%s","memoryId":"%s",
         "resultType":"SEARCH_RESULT_TYPE_MEMORY","title":"출시","summary":"화요일",
         "score":1,"evidenceIds":%s,"evidence":[%s]}]}
        """
            .formatted(
                workspace,
                UUID.randomUUID(),
                memory,
                new ObjectMapper().writeValueAsString(ids),
                String.join(",", evidence));
    return ids.getLast();
  }

  @Test
  @DisplayName("비회원과 미인증 사용자, 잘못된 질문은 검색을 요청하기 전에 거부한다")
  void rejectsBeforeSearching() throws Exception {
    UUID nonmember = users.findOrCreate("minsu-denied@momens.works", "비회원", null).id();
    mvc.perform(query()).andExpect(status().isUnauthorized());
    mvc.perform(authorized(nonmember)).andExpect(status().isForbidden());
    mvc.perform(authorized(member).content("{\"query\":\" \"}")).andExpect(status().isBadRequest());
    mvc.perform(authorized(member).content("{\"query\":\"출시\",\"top_k\":51}"))
        .andExpect(status().isBadRequest());
    assertThat(requestBody).isNull();
  }

  @Test
  @DisplayName("색인에 남은 근거도 공유 철회나 연결 해제, 원문 삭제 이후에는 노출하지 않는다")
  void rechecksConsentAndDeletion() throws Exception {
    jdbc.update("UPDATE source_connections SET metadata='{}' WHERE id=?", connection);
    assertNoEvidence();
    jdbc.update(
        "UPDATE source_connections SET metadata='{\"share_with_workspace\":true}',status='REVOKED' WHERE id=?",
        connection);
    assertNoEvidence();
    jdbc.update("UPDATE source_connections SET status='ACTIVE' WHERE id=?", connection);
    jdbc.update("UPDATE source_refs SET visibility='RESTRICTED' WHERE id=?", ref);
    assertNoEvidence();
    jdbc.update("UPDATE source_refs SET visibility='WORKSPACE',deleted_at=now() WHERE id=?", ref);
    assertNoEvidence();
  }

  @Test
  @DisplayName("저장소를 바꾸면 이전 저장소의 색인은 제외하고 대소문자가 다른 같은 저장소만 허용한다")
  void rejectsStaleGitHubEvidence() throws Exception {
    jdbc.update(
        """
        UPDATE source_connections SET source_type='GITHUB',
          metadata='{"share_with_workspace":true,"repository":"team/repo"}' WHERE id=?
        """,
        connection);
    jdbc.update(
        """
        UPDATE source_refs SET source_type='GITHUB',metadata='{"repository":{"full_name":"team/old"}}' WHERE id=?
        """,
        ref);
    response = response.replace("SOURCE_TYPE_NOTION", "SOURCE_TYPE_GITHUB");
    assertNoEvidence();
    jdbc.update(
        """
        UPDATE source_refs SET metadata='{"repository":{"full_name":"Team/Repo"}}' WHERE id=?
        """,
        ref);
    mvc.perform(authorized(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results.length()").value(1));
  }

  @ParameterizedTest
  @ValueSource(strings = {"NOTION", "GITHUB", "FIGMA", "SLACK"})
  @DisplayName("연결이 사라진 외부 원문은 제외하되 직접 추가한 링크는 허용한다")
  void rejectsOrphans(String type) throws Exception {
    jdbc.update(
        "UPDATE source_refs SET source_connection_id=NULL,source_type=? WHERE id=?", type, ref);
    assertNoEvidence();
    jdbc.update(
        "UPDATE source_refs SET source_object_type='link',source_object_id='https://example.com',source_url='https://example.com' WHERE id=?",
        ref);
    mvc.perform(authorized(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results.length()").value(1));
  }

  @Test
  @DisplayName("Figma 공유를 다시 켠 경우 현재 허용된 파일의 근거만 반환한다")
  void checksCurrentFigmaScope() throws Exception {
    jdbc.update(
        """
        UPDATE source_connections SET source_type='FIGMA',
          metadata='{"share_with_workspace":true,"file_keys":["Key1","Key2"]}' WHERE id=?
        """,
        connection);
    jdbc.update("UPDATE source_refs SET source_type='FIGMA',metadata='{}' WHERE id=?", ref);
    response = response.replace("SOURCE_TYPE_NOTION", "SOURCE_TYPE_FIGMA");
    assertNoEvidence();
    jdbc.update(
        "UPDATE source_refs SET metadata=jsonb_build_object('file_key','key1') WHERE id=?", ref);
    assertNoEvidence();
    jdbc.update(
        "UPDATE source_refs SET metadata=jsonb_build_object('file_key','Key1') WHERE id=?", ref);
    mvc.perform(authorized(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results.length()").value(1));
    jdbc.update(
        """
        UPDATE source_connections SET metadata='{"share_with_workspace":true,"file_keys":["Key2"]}' WHERE id=?
        """,
        connection);
    assertNoEvidence();
  }

  @ParameterizedTest
  @ValueSource(strings = {"화요일 [1]", "인용 없음", "timeout"})
  @DisplayName("답변 생성 도중 공유를 철회하면 성공과 인용 누락 및 시간 초과 모두 결과와 답변을 폐기한다")
  void revocationDuringGeneration(String answer) throws Exception {
    llm.respondWithAnswer(
        answer,
        () -> {
          jdbc.update("UPDATE source_connections SET metadata='{}' WHERE id=?", connection);
          if (answer.equals("timeout")) throw new IllegalStateException("provider timeout");
        });
    assertNoEvidence();
  }

  @Test
  @DisplayName("답변 생성 도중 워크스페이스에서 나가면 검색 결과를 반환하지 않는다")
  void revokedDuringGeneration() throws Exception {
    llm.respondWithAnswer(
        "화요일 [1]",
        () -> jdbc.update("DELETE FROM workspace_members WHERE workspace_id=?", workspace));
    mvc.perform(authorized(member)).andExpect(status().isForbidden());
  }

  @ParameterizedTest
  @ValueSource(strings = {"MOMENS_TASK", "MOMENS_INTERNAL"})
  @DisplayName("연결이 없는 내부 근거도 검색 서버가 비공개로 판정한 경우 제외한다")
  void internalEvidenceStillRequiresSharedVisibility(String type) throws Exception {
    jdbc.update(
        "UPDATE source_refs SET source_connection_id=NULL,source_type=? WHERE id=?", type, ref);
    mvc.perform(authorized(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results.length()").value(1));
    response = response.replace("VISIBILITY_WORKSPACE", "VISIBILITY_PRIVATE");
    assertNoEvidence();
  }

  @Test
  @DisplayName("검색 응답의 워크스페이스가 다르거나 응답이 잘못되면 외부 데이터를 반환하지 않는다")
  void rejectsInvalidRetrievalResults() throws Exception {
    response = response.replace(workspace.toString(), UUID.randomUUID().toString());
    mvc.perform(authorized(member)).andExpect(status().isBadGateway());
    response = "invalid";
    mvc.perform(authorized(member)).andExpect(status().isBadGateway());
    responseStatus = 409;
    mvc.perform(authorized(member)).andExpect(status().isServiceUnavailable());
  }

  @Test
  @DisplayName("검색 결과가 없거나 모델 응답이 잘못된 경우에도 검색 응답을 유지한다")
  void returnsEvidenceWhenAnswerUnavailable() throws Exception {
    for (String answer : List.of("인용 없음", "보이지 않는 근거 [1] [2]", "잘못된 번호 [9999999999999]")) {
      llm.respondWithAnswer(answer);
      mvc.perform(authorized(member))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.answer").doesNotExist())
          .andExpect(jsonPath("$.results.length()").value(1));
    }
    llm.respondWithSummary("잘못된 응답");
    mvc.perform(authorized(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.answer").doesNotExist())
        .andExpect(jsonPath("$.results.length()").value(1));
    response = "{\"workspaceId\":\"" + workspace + "\",\"query\":\"출시\"}";
    assertNoEvidence();
  }

  private void assertNoEvidence() throws Exception {
    mvc.perform(authorized(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results").isEmpty())
        .andExpect(jsonPath("$.evidence").isEmpty())
        .andExpect(jsonPath("$.answer").doesNotExist());
  }

  private MockHttpServletRequestBuilder query() {
    return post("/api/workspaces/{id}/minsu/query", workspace)
        .header("API-Version", "1")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"출시\"}");
  }

  private MockHttpServletRequestBuilder authorized(UUID userId) {
    return query().header("Authorization", "Bearer " + tokens.issueAccessToken(userId));
  }
}
