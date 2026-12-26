package works.momens.server.web.user;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.Principal;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.config.annotation.ApiVersionConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import works.momens.server.common.api.BusinessException;
import works.momens.server.support.api.GlobalExceptionHandler;
import works.momens.server.user.UserErrorCode;
import works.momens.server.user.UserService;

/**
 * {@code /api/me}의 실패 경로가 {@link GlobalExceptionHandler}를 거쳐 Standard 에러 body로 나가는지 검증하는 app 레벨 계약
 * 테스트. 핸들러 일반 매핑은 {@code GlobalExceptionHandlerTest}가, 성공 shape는 web 모듈의 {@code
 * UserControllerTest}가 본다.
 */
@WebMvcTest(UserController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class, MeApiContractTest.ApiVersioningTestConfig.class})
class MeApiContractTest {

  @Autowired private MockMvc mockMvc;
  @MockitoBean private UserService userService;

  private final Principal principal = UUID.randomUUID()::toString;

  @Test
  @DisplayName("USER_NOT_FOUND는 404와 Standard 에러 code로 렌더링된다")
  void userNotFoundRendersStandardError() throws Exception {
    when(userService.getProfile(any()))
        .thenThrow(new BusinessException(UserErrorCode.USER_NOT_FOUND));

    mockMvc
        .perform(get("/api/me").principal(principal).header("API-Version", "1"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("USER_NOT_FOUND"));
  }

  @Test
  @DisplayName("@Size 초과 요청은 COMMON_VALIDATION_FAILED와 details.fields로 매핑된다")
  void oversizeFieldFailsValidation() throws Exception {
    String tooLong = "a".repeat(256);

    mockMvc
        .perform(
            patch("/api/me")
                .principal(principal)
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + tooLong + "\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("name"));
  }

  @Test
  @DisplayName("공백 name 요청은 COMMON_VALIDATION_FAILED와 details.fields로 매핑된다")
  void blankNameFailsValidation() throws Exception {
    mockMvc
        .perform(
            patch("/api/me")
                .principal(principal)
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"   \"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("name"));
  }

  @Test
  @Timeout(5)
  @DisplayName("줄바꿈으로 끝나는 긴 name도 입력 길이에 비례한 시간 안에 거부한다")
  void rejectsLongNameInLinearTime() throws Exception {
    String longName = "a".repeat(50_000) + "\\n";

    mockMvc
        .perform(
            patch("/api/me")
                .principal(principal)
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + longName + "\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("허용하지 않는 avatar_preference 요청은 COMMON_VALIDATION_FAILED로 매핑된다")
  void unknownAvatarPreferenceFailsValidation() throws Exception {
    mockMvc
        .perform(
            patch("/api/me")
                .principal(principal)
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"avatar_preference\":\"emoji\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("avatar_preference"));
  }

  @Test
  @DisplayName("Principal이 없으면 AUTH_UNAUTHORIZED로 매핑된다")
  void missingPrincipalFailsAsUnauthorized() throws Exception {
    mockMvc
        .perform(get("/api/me").header("API-Version", "1"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_UNAUTHORIZED"));
  }

  @Test
  @DisplayName("Principal 이름이 UUID가 아니면 AUTH_INVALID_TOKEN으로 매핑된다")
  void invalidPrincipalNameFailsAsInvalidToken() throws Exception {
    Principal invalidPrincipal = () -> "not-a-uuid";

    mockMvc
        .perform(get("/api/me").principal(invalidPrincipal).header("API-Version", "1"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_INVALID_TOKEN"));
  }

  @TestConfiguration
  static class ApiVersioningTestConfig implements WebMvcConfigurer {
    @Override
    public void configureApiVersioning(ApiVersionConfigurer configurer) {
      configurer.useRequestHeader("API-Version").addSupportedVersions("1").setDefaultVersion("1");
    }
  }
}
