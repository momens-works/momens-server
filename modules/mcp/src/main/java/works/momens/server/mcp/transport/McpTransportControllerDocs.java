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
        description = "JSON-RPC 응답: 성공 결과 또는 JSON-RPC 오류",
        content =
            @Content(
                schema = @Schema(type = "object"),
                examples = {
                  @ExampleObject(
                      name = "TOOLS_LIST_RESULT",
                      summary = "tools/list 성공 응답",
                      description =
                          "호출 가능한 도구가 없는 경우의 응답입니다. `result`의 구조는 MCP 메서드와 프로토콜 버전에 따라 달라집니다.",
                      value =
                          """
                          {"jsonrpc":"2.0","id":1,"result":{"resultType":"complete","tools":[],"ttlMs":300000,"cacheScope":"private"}}
                          """),
                  @ExampleObject(
                      name = "INVALID_PARAMS",
                      summary = "-32602 Invalid params",
                      description = "요청 파라미터가 해당 MCP 메서드 및 프로토콜 버전에서 요구하는 형식이나 유효성 조건을 충족하지 않습니다.",
                      value =
                          """
                          {"jsonrpc":"2.0","id":1,"error":{"code":-32602,"message":"Invalid params"}}
                          """),
                  @ExampleObject(
                      name = "UNKNOWN_TOOL",
                      summary = "-32602 Unknown tool",
                      description = "지원하지 않는 MCP 도구를 호출했습니다.",
                      value =
                          """
                          {"jsonrpc":"2.0","id":1,"error":{"code":-32602,"message":"Unknown tool"}}
                          """),
                  @ExampleObject(
                      name = "INTERNAL_ERROR",
                      summary = "-32603 Internal error",
                      description = "MCP 도구 실행 중 예기치 않은 서버 오류가 발생했습니다.",
                      value =
                          """
                          {"jsonrpc":"2.0","id":1,"error":{"code":-32603,"message":"Internal error"}}
                          """),
                  @ExampleObject(
                      name = "LEGACY_METHOD_NOT_FOUND",
                      summary = "-32601 Method not found (2025-06-18, 2025-11-25 요청)",
                      description =
                          "지원하지 않는 MCP 메서드를 요청했습니다. 프로토콜 버전 2026-07-28에서는 동일한 오류를 HTTP 404 응답으로 반환합니다.",
                      value =
                          """
                          {"jsonrpc":"2.0","id":1,"error":{"code":-32601,"message":"Method not found"}}
                          """)
                })),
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
                      description =
                          "요청 본문의 JSON 파싱에 실패하여 요청의 `id`를 식별할 수 없으므로, 응답의 `id`는 `null`입니다.",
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
                      summary = "-32022 Unsupported protocol version (지원 버전: 2026-07-28)",
                      description =
                          "`MCP-Protocol-Version` 헤더와 요청 본문의 `_meta`에 명시된 프로토콜 버전은 일치하지만,"
                              + " 지원하는 프로토콜 버전인 2026-07-28과 일치하지 않습니다.",
                      value =
                          """
                          {"jsonrpc":"2.0","id":1,"error":{"code":-32022,\
                          "message":"Unsupported protocol version",\
                          "data":{"supported":["2026-07-28"],"requested":"2025-03-26"}}}
                          """),
                  @ExampleObject(
                      name = "UNSUPPORTED_LEGACY_PROTOCOL_VERSION",
                      summary =
                          "-32022 Unsupported protocol version (지원 버전: 2025-06-18, 2025-11-25)",
                      description =
                          "`Mcp-Method` 헤더와 요청 본문의 `_meta`에 프로토콜 버전이 모두 명시되지 않은 요청에서"
                              + " 지원하지 않는 프로토콜 버전을 지정했습니다. 지원하는 프로토콜 버전은 2025-06-18과"
                              + " 2025-11-25입니다.",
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
        content =
            @Content(
                schema = @Schema(type = "object"),
                examples =
                    @ExampleObject(
                        name = "INVALID_ORIGIN",
                        summary = "-32000 Invalid Origin header",
                        description =
                            "허용되지 않은 Origin의 요청에 대한 오류 응답입니다. 특정 JSON-RPC 요청에 대한 처리 결과가 아니므로 응답의 `id`는 `null`입니다.",
                        value =
                            """
                            {"jsonrpc":"2.0","id":null,"error":{"code":-32000,"message":"Invalid Origin header"}}
                            """))),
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
                        description =
                            "프로토콜 버전 2025-06-18과 2025-11-25에서는 동일한 JSON-RPC 오류를 HTTP 200 응답으로 반환합니다.",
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
