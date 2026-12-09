package works.momens.server.mcp.transport.internal;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import works.momens.server.mcp.configuration.McpEndpointProperties;

@RequiredArgsConstructor
class McpOriginValidationFilter extends OncePerRequestFilter {

  private final McpEndpointProperties endpointProperties;
  private final McpTransportResponseFactory responseFactory;
  private final ObjectMapper objectMapper;

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !request.getRequestURI().equals("/api/mcp")
        && !request.getRequestURI().startsWith("/api/mcp/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String origin = request.getHeader(HttpHeaders.ORIGIN);
    if (origin != null && !endpointProperties.allowsOrigin(origin)) {
      ResponseEntity<JsonNode> rejection =
          responseFactory.forbidden(null, -32000, "Invalid Origin header");
      response.setStatus(rejection.getStatusCode().value());
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
      objectMapper.writeValue(response.getOutputStream(), rejection.getBody());
      return;
    }
    filterChain.doFilter(request, response);
  }
}
