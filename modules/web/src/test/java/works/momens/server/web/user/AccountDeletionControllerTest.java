package works.momens.server.web.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.Principal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import works.momens.server.accountdeletion.AccountDeletion;
import works.momens.server.auth.WebAuthCookieUpdate;
import works.momens.server.auth.WebAuthSession;

/** 요청 본문의 검증과 쿠키 헤더 전달만 확인합니다. 탈퇴 처리와 응답은 app 모듈의 통합 테스트에서 검증합니다. */
@WebMvcTest(AccountDeletionController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(UserControllerTest.ApiVersioningTestConfig.class)
class AccountDeletionControllerTest {

  private static final UUID USER_ID = UUID.fromString("5d2f7f3a-5db1-4f2c-8b9e-13607dd1f5e8");

  @Autowired private MockMvc mockMvc;
  @MockitoBean private AccountDeletion accountDeletion;
  @MockitoBean private WebAuthSession webAuthSession;

  private final Principal principal = USER_ID::toString;

  @Test
  @DisplayName("탈퇴에 성공하면 auth가 만든 쿠키 삭제 헤더를 응답에 붙인다")
  void clearsCookiesAfterDeletion() throws Exception {
    when(webAuthSession.logout(any()))
        .thenReturn(new WebAuthCookieUpdate(List.of("access_token=; Path=/")));

    ResultActions result =
        deleteAccount("{\"user_id\":\"" + USER_ID + "\",\"confirmed_workspace_ids\":[]}")
            .andExpect(status().isNoContent());

    verify(accountDeletion).delete(USER_ID, Set.of());
    assertThat(result.andReturn().getResponse().getHeaders("Set-Cookie"))
        .containsExactly("access_token=; Path=/");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"confirmed_workspace_ids\":[]}",
        "{\"user_id\":\"5d2f7f3a-5db1-4f2c-8b9e-13607dd1f5e8\"}",
        "{\"user_id\":\"5d2f7f3a-5db1-4f2c-8b9e-13607dd1f5e8\",\"confirmed_workspace_ids\":[null]}"
      })
  @DisplayName("확인한 계정이나 동의한 워크스페이스 목록이 없거나 비어 있는 ID가 있으면 탈퇴를 처리하지 않는다")
  void rejectsMissingConfirmation(String body) throws Exception {
    deleteAccount(body).andExpect(status().isBadRequest());

    verify(accountDeletion, never()).delete(any(), any());
  }

  private ResultActions deleteAccount(String body) throws Exception {
    return mockMvc.perform(
        post("/api/me/deletion")
            .principal(principal)
            .header("API-Version", "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }
}
