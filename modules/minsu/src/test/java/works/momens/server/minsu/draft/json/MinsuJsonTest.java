package works.momens.server.minsu.draft.json;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MinsuJsonTest {

  @Test
  @DisplayName("JSON null을 읽으면 빈 값을 반환한다")
  void readsJsonNullAsEmpty() {
    assertThat(new MinsuJson().read("null", Draft.class)).isEmpty();
  }

  private record Draft(String title) {}
}
