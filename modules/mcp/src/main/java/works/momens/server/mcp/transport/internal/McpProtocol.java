package works.momens.server.mcp.transport.internal;

import java.util.List;

/**
 * 지원하는 MCP 프로토콜 버전을 정의합니다.
 *
 * <p>지원 버전을 변경할 때는 API 계약과 문서의 일관성을 유지할 수 있도록 {@code McpTransportControllerDocs}에 정의된 응답 예시와 헤더 예시도
 * 함께 갱신해야 합니다. 현재 지원 버전과 문서에 명시된 버전의 일치 여부는 자동으로 검증되지 않습니다.
 */
final class McpProtocol {

  static final String VERSION = "2026-07-28";

  /** 첫 항목은 initialize에서 지원하지 않는 버전을 요청받았을 때 대신 제시하는 버전입니다. */
  static final List<String> LEGACY_VERSIONS = List.of("2025-11-25", "2025-06-18");

  static final String VERSION_HEADER = "MCP-Protocol-Version";
  static final String METHOD_HEADER = "Mcp-Method";
  static final String NAME_HEADER = "Mcp-Name";
  static final String SERVER_NAME = "momens-mcp";
  static final String SERVER_VERSION = "0.1.0";

  private McpProtocol() {}
}
