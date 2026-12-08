package works.momens.server.mcp.transport;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

@Tag(name = "McpTransport", description = "MCP Streamable HTTP transport API")
interface McpTransportControllerDocs {

  @Operation(operationId = "mcpPost", summary = "MCP Streamable HTTP transport")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "JSON-RPC response",
        content = @Content(schema = @Schema(type = "object"))),
    @ApiResponse(
        responseCode = "202",
        description = "Notification accepted from a 2025-06-18 or 2025-11-25 client",
        content = @Content),
    @ApiResponse(
        responseCode = "400",
        description = "JSON-RPC 오류: 파싱 오류, 유효하지 않은 요청, 헤더 불일치 또는 지원하지 않는 프로토콜 버전",
        content =
            @Content(
                schema = @Schema(type = "object"),
                examples = {
                  @ExampleObject(
                      name = "PARSE_ERROR",
                      summary = "-32700 Parse error",
                      value =
                          """
                          {"jsonrpc":"2.0","id":null,"error":{"code":-32700,"message":"Parse error"}}
                          """),
                  @ExampleObject(
                      name = "INVALID_REQUEST",
                      summary = "-32600 Invalid Request",
                      description = "MCP JSON-RPC 메시지 형식 또는 프로토콜 버전별 요청 규칙을 충족하지 않습니다.",
                      value =
                          """
                          {"jsonrpc":"2.0","id":null,"error":{"code":-32600,"message":"Invalid Request"}}
                          """),
                  @ExampleObject(
                      name = "HEADER_MISMATCH",
                      summary = "-32020 Header mismatch",
                      description = "요청 헤더가 MCP 프로토콜에서 요구하는 조건을 충족하지 않거나 요청 본문과 일치하지 않습니다.",
                      value =
                          """
                          {"jsonrpc":"2.0","id":1,"error":{"code":-32020,"message":"Header mismatch"}}
                          """),
                  @ExampleObject(
                      name = "UNSUPPORTED_PROTOCOL_VERSION",
                      summary = "-32022 Unsupported protocol version (2026-07-28)",
                      description = "지원하지 않는 MCP 프로토콜 버전을 지정했습니다.",
                      value =
                          """
                          {"jsonrpc":"2.0","id":1,"error":{"code":-32022,\
                          "message":"Unsupported protocol version",\
                          "data":{"supported":["2026-07-28"],"requested":"2025-03-26"}}}
                          """),
                  @ExampleObject(
                      name = "UNSUPPORTED_LEGACY_PROTOCOL_VERSION",
                      summary = "-32022 Unsupported protocol version (legacy)",
                      description = "이전 버전의 MCP 클라이언트와의 호환을 위해 지원하는 프로토콜 버전의 범위를 벗어났습니다.",
                      value =
                          """
                          {"jsonrpc":"2.0","id":1,"error":{"code":-32022,\
                          "message":"Unsupported protocol version",\
                          "data":{"supported":["2025-11-25","2025-06-18"],"requested":"2025-03-26"}}}
                          """)
                })),
    @ApiResponse(
        responseCode = "401",
        description = "Bearer authentication required",
        headers =
            @Header(
                name = "WWW-Authenticate",
                description =
                    "클라이언트가 인가 서버 정보를 확인하는 데 필요한 Protected Resource Metadata의 URL을 제공합니다(RFC 9728).",
                schema = @Schema(type = "string"),
                example =
                    "Bearer resource_metadata=\"https://api.momens.works/.well-known/oauth-protected-resource/api/mcp\""),
        content = @Content),
    @ApiResponse(
        responseCode = "403",
        description = "Origin is not allowed",
        content = @Content(schema = @Schema(type = "object"))),
    @ApiResponse(
        responseCode = "404",
        description = "MCP method not found in a 2026-07-28 request",
        content =
            @Content(
                schema = @Schema(type = "object"),
                examples =
                    @ExampleObject(
                        name = "METHOD_NOT_FOUND",
                        summary = "-32601 Method not found",
                        value =
                            """
                            {"jsonrpc":"2.0","id":1,"error":{"code":-32601,"message":"Method not found"}}
                            """)))
  })
  @Parameters({
    @Parameter(
        name = "MCP-Protocol-Version",
        in = ParameterIn.HEADER,
        required = false,
        description =
            "Required for 2026-07-28 requests. 2025-06-18 and 2025-11-25 clients may omit it.",
        schema = @Schema(type = "string", example = "2026-07-28")),
    @Parameter(
        name = "Mcp-Method",
        in = ParameterIn.HEADER,
        required = false,
        description =
            "Required for 2026-07-28 requests. Without it, the request is handled as 2025-06-18 or 2025-11-25.",
        schema = @Schema(type = "string", example = "tools/list")),
    @Parameter(
        name = "Accept",
        in = ParameterIn.HEADER,
        required = true,
        description = "Clients should advertise both JSON and SSE response support.",
        schema = @Schema(type = "string", example = "application/json, text/event-stream")),
    @Parameter(
        name = "Mcp-Name",
        in = ParameterIn.HEADER,
        required = false,
        description =
            "Required for 2026-07-28 tools/call, resources/read, and prompts/get; supports the Base64 sentinel format.",
        schema = @Schema(type = "string"))
  })
  @RequestBody(required = true, content = @Content(schema = @Schema(type = "object")))
  ResponseEntity<JsonNode> post(String request, HttpServletRequest httpServletRequest);
}
