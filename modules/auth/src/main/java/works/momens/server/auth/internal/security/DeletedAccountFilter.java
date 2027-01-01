package works.momens.server.auth.internal.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.CurrentUser;
import works.momens.server.user.UserService;

/**
 * 탈퇴한 사용자의 access token을 거부합니다. access token은 폐기할 수 없어 만료될 때까지 서명 검증을 통과하므로, 인증된 요청마다 탈퇴 여부를 조회합니다.
 *
 * <p>필터에서 던진 예외는 전역 예외 핸들러에 닿지 않아 Standard 에러 shape를 벗어나므로, 조회에 실패하면 여기서 직접 응답합니다.
 */
@Slf4j
@RequiredArgsConstructor
class DeletedAccountFilter extends OncePerRequestFilter {

  private final UserService userService;
  private final SecurityErrorWriter errorWriter;

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null) {
      boolean deleted;
      try {
        deleted = userService.isDeleted(CurrentUser.id(authentication));
      } catch (BusinessException e) {
        errorWriter.write(response, e.getErrorCode());
        return;
      } catch (RuntimeException e) {
        log.error("deleted account check failed userId={}", authentication.getName(), e);
        errorWriter.write(response, CommonErrorCode.COMMON_INTERNAL_SERVER_ERROR);
        return;
      }
      if (deleted) {
        errorWriter.write(response, CommonErrorCode.AUTH_ACCOUNT_DELETED);
        return;
      }
    }
    chain.doFilter(request, response);
  }
}
