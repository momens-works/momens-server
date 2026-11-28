package works.momens.server.common.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.Principal;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CurrentUserTest {

  @Test
  @DisplayName("principal 이름이 UUID면 사용자 id로 반환한다")
  void returnsUserIdFromPrincipalName() {
    UUID userId = UUID.randomUUID();
    Principal principal = userId::toString;

    assertThat(CurrentUser.id(principal)).isEqualTo(userId);
  }

  @Test
  @DisplayName("principal이 없으면 AUTH_UNAUTHORIZED로 거부한다")
  void throwsUnauthorizedWhenPrincipalNull() {
    assertThatThrownBy(() -> CurrentUser.id(null))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_UNAUTHORIZED);
  }

  @Test
  @DisplayName("principal 이름이 UUID가 아니면 AUTH_INVALID_TOKEN으로 거부한다")
  void throwsInvalidTokenWhenPrincipalNameNotUuid() {
    Principal principal = () -> "not-a-uuid";

    assertThatThrownBy(() -> CurrentUser.id(principal))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_INVALID_TOKEN);
  }

  @Test
  @DisplayName("principal 이름이 null이면 AUTH_INVALID_TOKEN으로 거부한다")
  void throwsInvalidTokenWhenPrincipalNameNull() {
    Principal principal = () -> null;

    assertThatThrownBy(() -> CurrentUser.id(principal))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_INVALID_TOKEN);
  }
}
