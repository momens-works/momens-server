package works.momens.server.web.project.dto.response;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import works.momens.server.project.milestone.MilestoneDetail;

class WebMilestoneResponseTest {

  @Test
  @DisplayName("마일스톤 상세의 version을 응답에 그대로 옮긴다")
  void fromCopiesVersion() {
    Instant now = Instant.parse("2026-12-02T00:00:00Z");
    MilestoneDetail detail =
        new MilestoneDetail(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "마일스톤",
            null,
            null,
            "active",
            List.of(),
            "planned",
            0,
            null,
            null,
            now,
            now,
            7);

    assertThat(WebMilestoneResponse.from(detail).version()).isEqualTo(7);
  }
}
