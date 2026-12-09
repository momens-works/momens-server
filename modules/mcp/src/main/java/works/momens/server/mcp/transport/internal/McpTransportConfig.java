package works.momens.server.mcp.transport.internal;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import tools.jackson.databind.ObjectMapper;
import works.momens.server.mcp.configuration.McpEndpointProperties;

@Configuration
class McpTransportConfig {

  @Bean
  @Order(0)
  SecurityFilterChain mcpSecurityFilterChain(
      HttpSecurity http,
      McpEndpointProperties endpointProperties,
      McpTransportResponseFactory responseFactory,
      ObjectMapper objectMapper)
      throws Exception {
    return http.securityMatcher(
            "/api/mcp",
            "/api/mcp/**",
            "/.well-known/oauth-protected-resource/api/mcp",
            "/.well-known/oauth-authorization-server/api")
        // MCP transport is stateless and authenticates requests with Bearer tokens, not cookies.
        .csrf(csrf -> csrf.ignoringRequestMatchers("/api/mcp", "/api/mcp/**"))
        // MCP 요청의 Origin 허용 여부는 웹 CORS 정책과 독립적으로 판단해야 하므로,
        // Spring Security가 자동으로 적용하는 CORS 설정을 비활성화합니다.
        .cors(AbstractHttpConfigurer::disable)
        .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
        .addFilterBefore(
            new McpOriginValidationFilter(endpointProperties, responseFactory, objectMapper),
            AuthorizationFilter.class)
        .build();
  }
}
