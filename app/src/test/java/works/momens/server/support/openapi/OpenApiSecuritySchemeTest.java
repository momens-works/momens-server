package works.momens.server.support.openapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;

/**
 * OpenApiConfig가 선언한 Bearer 스킴이 {@code /api/v3/api-docs}에 실제로 들어가는지 검증한다. springdoc 버전에 따라 개별
 * operation에서 {@code @SecurityRequirements}(빈 값)로 전역 요구를 지우는 동작이 달라질 수 있어(MOM-83 설계 검토), 생성된 문서로 직접
 * 확인한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OpenApiSecuritySchemeTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;

  private JsonNode apiDocs() throws Exception {
    String body =
        mockMvc
            .perform(get("/api/v3/api-docs"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return new ObjectMapper().readTree(body);
  }

  @Test
  @DisplayName("bearerAuth 스킴을 http bearer JWT로 선언한다")
  void declaresBearerJwtSecurityScheme() throws Exception {
    JsonNode scheme = apiDocs().path("components").path("securitySchemes").path("bearerAuth");

    assertThat(scheme.isMissingNode()).as("bearerAuth scheme must be declared").isFalse();
    assertThat(scheme.path("type").asString()).isEqualTo("http");
    assertThat(scheme.path("scheme").asString()).isEqualTo("bearer");
    assertThat(scheme.path("bearerFormat").asString()).isEqualTo("JWT");
  }

  @Test
  @DisplayName("전역 security에 bearerAuth 요구를 적용한다")
  void appliesBearerRequirementGlobally() throws Exception {
    JsonNode security = apiDocs().path("security");

    assertThat(security.isArray()).isTrue();
    boolean requiresBearer = false;
    for (JsonNode requirement : security) {
      if (requirement.has("bearerAuth")) {
        requiresBearer = true;
      }
    }
    assertThat(requiresBearer).as("global security must require bearerAuth").isTrue();
  }

  @Test
  @DisplayName("공개 엔드포인트는 빈 security로 전역 요구를 덮어쓴다")
  void exemptsPublicAuthEndpointsFromSecurity() throws Exception {
    JsonNode paths = apiDocs().path("paths");

    Map<String, String> publicEndpoints =
        Map.ofEntries(
            Map.entry("/api/auth/google/token", "post"),
            Map.entry("/api/auth/apple/token", "post"),
            Map.entry("/api/auth/apple/notifications", "post"),
            Map.entry("/api/auth/refresh", "post"),
            Map.entry("/api/auth/logout", "post"),
            Map.entry("/api/auth/google/login", "get"),
            Map.entry("/api/auth/google/callback", "get"),
            Map.entry("/api/auth/apple/login", "get"),
            Map.entry("/api/auth/apple/callback", "post"),
            Map.entry("/api/auth/web/refresh", "post"),
            Map.entry("/api/auth/web/logout", "post"),
            Map.entry("/api/mobile/app-update", "get"));

    for (Map.Entry<String, String> endpoint : publicEndpoints.entrySet()) {
      JsonNode security = paths.path(endpoint.getKey()).path(endpoint.getValue()).path("security");
      assertThat(security.isArray())
          .as(endpoint.getKey() + " must override global security")
          .isTrue();
      assertThat(security)
          .as(endpoint.getKey() + " must have empty security so no padlock is shown")
          .isEmpty();
    }
  }

  @Test
  @DisplayName("보호 엔드포인트는 security를 덮어쓰지 않고 전역 요구를 상속한다")
  void protectedEndpointInheritsGlobalSecurity() throws Exception {
    JsonNode operation = apiDocs().path("paths").path("/api/me").path("get");

    assertThat(operation.isMissingNode()).as("/api/me GET must be documented").isFalse();
    assertThat(operation.path("security").isMissingNode())
        .as("protected endpoint inherits global security instead of overriding it")
        .isTrue();
  }
}
