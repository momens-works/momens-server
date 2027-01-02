package works.momens.server.workspace.invitation.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InvitationEmailMaskTest {

  @ParameterizedTest
  @CsvSource({"minsu@momens.works, m•••@momens.works", "m@momens.works, •••@momens.works"})
  @DisplayName("이메일 아이디의 첫 글자와 도메인만 표시하며 아이디가 한 글자인 경우에는 아이디 전체를 마스킹한다")
  void hidesLocalPart(String email, String masked) {
    assertThat(InvitationEmailMask.mask(email)).isEqualTo(masked);
  }
}
