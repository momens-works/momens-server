package works.momens.server.mobile.user;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.Principal;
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

/** 요청 본문의 검증만 확인합니다. 탈퇴 처리와 응답은 app 모듈의 통합 테스트에서 검증합니다. */
@WebMvcTest(MobileAccountDeletionController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(MobileUserControllerTest.ApiVersioningTestConfig.class)
class MobileAccountDeletionControllerTest {

  private static final UUID USER_ID = UUID.fromString("5d2f7f3a-5db1-4f2c-8b9e-13607dd1f5e8");

  @Autowired private MockMvc mockMvc;
  @MockitoBean private AccountDeletion accountDeletion;

  private final Principal principal = USER_ID::toString;

  @Test
  @DisplayName("함께 삭제할 워크스페이스가 없으면 빈 목록으로 탈퇴를 요청한다")
  void acceptsEmptyConfirmation() throws Exception {
    deleteAccount("{\"confirmed_workspace_ids\":[]}").andExpect(status().isNoContent());

    verify(accountDeletion).delete(USER_ID, Set.of());
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "{\"confirmed_workspace_ids\":[null]}"})
  @DisplayName("동의한 워크스페이스 목록이 없거나 비어 있는 ID가 있으면 탈퇴를 처리하지 않는다")
  void rejectsMissingConfirmation(String body) throws Exception {
    deleteAccount(body).andExpect(status().isBadRequest());

    verify(accountDeletion, never()).delete(any(), any());
  }

  private ResultActions deleteAccount(String body) throws Exception {
    return mockMvc.perform(
        post("/api/mobile/me/deletion")
            .principal(principal)
            .header("API-Version", "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }
}
