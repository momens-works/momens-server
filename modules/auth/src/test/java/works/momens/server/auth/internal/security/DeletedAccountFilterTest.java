package works.momens.server.auth.internal.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import works.momens.server.user.UserService;

class DeletedAccountFilterTest {

  private final UserService userService = mock(UserService.class);
  private final DeletedAccountFilter filter =
      new DeletedAccountFilter(
          userService,
          new SecurityErrorWriter(
              new StaticListableBeanFactory().getBeanProvider(ObjectMapper.class)));
  private final MockHttpServletResponse response = new MockHttpServletResponse();
  private final MockFilterChain chain = new MockFilterChain();

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @DisplayName("탈퇴 여부를 조회하지 못하면 요청을 처리하지 않고 Standard 에러 형식의 500으로 응답한다")
  void respondsServerErrorWhenLookupFails() throws Exception {
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken(UUID.randomUUID().toString(), null));
    when(userService.isDeleted(any())).thenThrow(new DataAccessResourceFailureException("down"));

    filter.doFilter(new MockHttpServletRequest(), response, chain);

    assertThat(response.getStatus()).isEqualTo(500);
    assertThat(response.getContentAsString()).contains("COMMON_INTERNAL_SERVER_ERROR");
    assertThat(chain.getRequest()).isNull();
  }

  @Test
  @DisplayName("토큰의 사용자 식별자가 UUID가 아니면 401 AUTH_INVALID_TOKEN으로 응답한다")
  void rejectsNonUuidSubject() throws Exception {
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken("not-a-uuid", null));

    filter.doFilter(new MockHttpServletRequest(), response, chain);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getContentAsString()).contains("AUTH_INVALID_TOKEN");
    assertThat(chain.getRequest()).isNull();
  }

  @Test
  @DisplayName("인증 정보가 없으면 탈퇴 여부를 조회하지 않고 다음 필터로 넘긴다")
  void skipsLookupWithoutAuthentication() throws Exception {
    filter.doFilter(new MockHttpServletRequest(), response, chain);

    verifyNoInteractions(userService);
    assertThat(chain.getRequest()).isNotNull();
  }
}
