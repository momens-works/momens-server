package works.momens.server.mcp.transport.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;
import works.momens.server.mcp.configuration.McpEndpointProperties;

class McpOriginValidationFilterTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private final McpEndpointProperties properties =
      new McpEndpointProperties(
          URI.create("https://api.momens.works/api/mcp"),
          List.of(URI.create("https://app.momens.works")));
  private final McpOriginValidationFilter filter =
      new McpOriginValidationFilter(
          properties, new McpTransportResponseFactory(mapper, properties), mapper);

  @Test
  @DisplayName("허용되지 않은 Origin의 MCP 요청에는 HTTP 403과 요청 ID가 없는 JSON-RPC 오류를 반환한다")
  void rejectsUntrustedOriginOnTransportEndpoint() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/mcp");
    request.addHeader("Origin", "https://attacker.example");
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, new MockFilterChain());

    assertThat(response.getStatus()).isEqualTo(403);
    assertThat(response.getContentType()).isEqualTo("application/json");
    assertThat(mapper.readTree(response.getContentAsString()))
        .isEqualTo(
            mapper.readTree(
                """
                {"jsonrpc":"2.0","id":null,"error":{"code":-32000,"message":"Invalid Origin header"}}
                """));
  }

  @Test
  @DisplayName("설정된 Origin이나 Origin이 없는 요청은 통과시킨다")
  void acceptsConfiguredAndMissingOrigins() throws Exception {
    MockHttpServletRequest configured = new MockHttpServletRequest("POST", "/api/mcp");
    configured.addHeader("Origin", "https://app.momens.works");
    MockHttpServletResponse configuredResponse = new MockHttpServletResponse();
    filter.doFilter(configured, configuredResponse, new MockFilterChain());

    MockHttpServletRequest absent = new MockHttpServletRequest("POST", "/api/mcp");
    MockHttpServletResponse absentResponse = new MockHttpServletResponse();
    filter.doFilter(absent, absentResponse, new MockFilterChain());

    assertThat(configuredResponse.getStatus()).isEqualTo(200);
    assertThat(absentResponse.getStatus()).isEqualTo(200);
  }
}
