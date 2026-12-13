package works.momens.server.observability;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;

/**
 * 바깥 가동 점검 경로 {@code /api/health}(MOM-0968).
 *
 * <p>점검 도구는 인증 정보도 {@code API-Version} 헤더도 보내지 않으므로, 둘 다 없이 200을 받아야 한다. 공개 경로라서 상태만 돌려주고 구성 요소는
 * 드러내지 않는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ExternalHealthEndpointIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;

  @Test
  @DisplayName("인증과 API-Version 헤더 없이 요청해도 UP 상태를 200으로 응답한다")
  void respondsUpWithoutCredentials() throws Exception {
    mockMvc
        .perform(get("/api/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"));
  }

  @Test
  @DisplayName("구성 요소와 세부 정보는 응답에 포함하지 않는다")
  void hidesComponents() throws Exception {
    mockMvc
        .perform(get("/api/health"))
        .andExpect(jsonPath("$.components").doesNotExist())
        .andExpect(jsonPath("$.details").doesNotExist());
  }
}
