package works.momens.server.support.openapi;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.TryCatchBlock;
import java.util.List;
import works.momens.server.common.api.BusinessException;

/**
 * 도메인 에러 코드에 도달하는 호출을 감싸면서 {@code BusinessException}이나 그 상위 타입을 잡는 {@code try} 블록의 등록 목록입니다.
 *
 * <p>이러한 {@code try} 블록은 {@code catch} 블록의 처리 방식에 따라 호출 경로 탐색 여부가 달라집니다. ArchUnit은 {@code catch}
 * 블록에서 예외를 다시 던지는지 확인하는 데 필요한 정보를 제공하지 않으므로, 처리 방식을 직접 확인한 뒤 해당 메서드와 함께 등록합니다.
 *
 * <ul>
 *   <li>{@code TRANSLATES}: 예외를 잡아 JSON 에러 응답이 아닌 다른 응답으로 변환합니다. 도메인 에러 코드가 클라이언트에 전달되지 않으므로 {@code
 *       try} 블록 내부의 호출은 탐색하지 않습니다.
 *   <li>{@code RETHROWS}: 예외를 잡은 뒤 다시 던집니다. 도메인 에러 코드가 클라이언트에 전달되므로 {@code try} 블록 내부의 호출도 탐색합니다.
 * </ul>
 *
 * <p>각 항목에는 처리 방식과 판단 근거를 함께 기록합니다. {@code ExceptionCatchingTryBlocksTest}가 등록 목록과 코드를 대조하므로 이 조건에
 * 해당하는 {@code try} 블록을 추가할 때는 처리 방식과 관계없이 목록에 등록해야 합니다.
 *
 * <p>처리 방식은 메서드 단위로 적용합니다. 등록된 메서드에 같은 조건의 {@code try} 블록을 추가하면 새 블록에도 해당 메서드에 등록된 처리 방식을 적용합니다.
 */
final class ExceptionCatchingTryBlocks {

  static final List<RegisteredTryBlock> REGISTERED =
      List.of(
          new RegisteredTryBlock(
              "works.momens.server.auth.internal.web.WebAuthSessionImpl.completeGoogleLogin(jakarta.servlet.http.HttpServletRequest, java.lang.String, java.lang.String)",
              Handling.TRANSLATES,
              "Google OAuth 로그인이 실패하면 예외를 잡아 JSON 에러 응답 대신 실패 주소로 리다이렉트합니다."),
          new RegisteredTryBlock(
              "works.momens.server.auth.internal.web.WebAuthSessionImpl.startAppleLogin()",
              Handling.TRANSLATES,
              "웹 Apple 로그인 설정이 누락된 경우에도 사용자가 로그인 화면에서 실패 원인을 확인할 수 있도록 JSON 오류 응답 대신 로그인 실패 URL로 리다이렉트합니다."),
          new RegisteredTryBlock(
              "works.momens.server.auth.internal.web.WebAuthSessionImpl.completeAppleLogin(jakarta.servlet.http.HttpServletRequest, java.lang.String, java.lang.String, java.lang.String, java.lang.String)",
              Handling.TRANSLATES,
              "웹 Apple 로그인에 실패하면 사용자가 로그인 화면으로 돌아가 다시 시도할 수 있도록 JSON 오류 응답 대신 로그인 실패 URL로 리다이렉트합니다."),
          new RegisteredTryBlock(
              "works.momens.server.auth.internal.web.WebAuthSessionImpl.refresh(jakarta.servlet.http.HttpServletRequest)",
              Handling.RETHROWS,
              "제출된 refresh 쿠키가 무효하면 같은 에러 코드에 쿠키 삭제 헤더를 실은 WebAuthRefreshFailedException으로, 그 밖에는 잡은 예외를 그대로 다시 던집니다."),
          new RegisteredTryBlock(
              "works.momens.server.mcp.tools.internal.McpToolService.call(java.lang.String, tools.jackson.databind.JsonNode, works.momens.server.mcp.transport.McpAuthenticationContext)",
              Handling.RETHROWS,
              "알려진 쓰기 검증·권한·미존재 오류만 tool error로 바꾸고 나머지 BusinessException은 다시 던집니다."),
          new RegisteredTryBlock(
              "works.momens.server.mcp.transport.internal.McpTransportMethodHandler.callTool(tools.jackson.databind.JsonNode, tools.jackson.databind.JsonNode, works.momens.server.mcp.transport.McpAuthenticationContext)",
              Handling.TRANSLATES,
              "도구에서 전파된 RuntimeException을 일반 JSON-RPC Internal error로 바꾸므로 도메인 에러 코드를 노출하지 않습니다."),
          new RegisteredTryBlock(
              "works.momens.server.source.presentation.SourceOAuthCallbackController.callback(java.lang.String, java.lang.String, java.lang.String)",
              Handling.TRANSLATES,
              "돌아갈 URL이 설정되어 있으면 source 연결 승인 실패를 JSON 에러 응답 대신 그 URL의 ?error= 리다이렉트로 바꿉니다."));

  private ExceptionCatchingTryBlocks() {}

  static boolean isInTranslatingTryBlock(JavaAccess<?> access) {
    return access.getContainingTryBlocks().stream()
        .filter(ExceptionCatchingTryBlocks::catchesBusinessException)
        .anyMatch(
            tryBlock -> isRegisteredAs(tryBlock.getOwner().getFullName(), Handling.TRANSLATES));
  }

  static boolean catchesBusinessException(TryCatchBlock tryBlock) {
    return tryBlock.getCaughtThrowables().stream()
        .anyMatch(caught -> caught.reflect().isAssignableFrom(BusinessException.class));
  }

  private static boolean isRegisteredAs(String codeUnitFullName, Handling handling) {
    return REGISTERED.stream()
        .anyMatch(registered ->
            registered.codeUnitFullName().equals(codeUnitFullName)
                && registered.handling() == handling);
  }

  record RegisteredTryBlock(String codeUnitFullName, Handling handling, String reason) {}

  enum Handling {
    TRANSLATES,
    RETHROWS
  }
}
