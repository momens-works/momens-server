package works.momens.server.workspace.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class InvitationEmailSenderImplTest {

  private final List<EmailMessage> sent = new ArrayList<>();

  private InvitationEmailSender sender(String acceptUrl) {
    return new InvitationEmailSenderImpl(
        sent::add,
        new InvitationEmailProperties(acceptUrl, "no-reply@momens.works", "help@momens.works"));
  }

  private InvitationEmail invitation(String inviterName) {
    return new InvitationEmail(
        "모먼스<script>",
        inviterName,
        "gildong@momens.works",
        "cheolsu@momens.works",
        "member",
        "raw-token",
        Instant.parse("2026-08-28T09:05:03Z"));
  }

  @Test
  @DisplayName("초대 메일은 레거시 템플릿 값을 채우고 HTML에서 워크스페이스 이름을 escape한다")
  void rendersLegacyTemplateValues() {
    sender("https://app.momens.works/invite").send(invitation(""));

    EmailMessage message = sent.getFirst();
    assertThat(message.to()).isEqualTo("cheolsu@momens.works");
    assertThat(message.subject()).isEqualTo("You're invited to join 모먼스<script> on Momens");
    assertThat(message.text())
        .contains("A workspace admin invited you to join 모먼스<script> on Momens")
        .contains("https://app.momens.works/invite?token=raw-token")
        .contains("Fri, 28 Aug 2026 09:05:03 UTC")
        .contains("gildong@momens.works")
        .contains("help@momens.works");
    assertThat(message.html()).doesNotContain("{{.").contains("모먼스&lt;script&gt;");
  }

  @Test
  @DisplayName("인증번호 메일은 초대받은 이메일로 발송하며 HTML과 텍스트 본문에 모두 인증번호를 포함한다")
  void rendersVerificationCode() {
    sender("https://app.momens.works/invite")
        .sendVerificationCode(
            new InvitationVerificationCodeEmail(
                "모먼스<script>", "cheolsu@momens.works", "012345", Duration.ofMinutes(10)));

    EmailMessage message = sent.getFirst();
    assertThat(message.to()).isEqualTo("cheolsu@momens.works");
    assertThat(message.text()).doesNotContain("{{.").contains("012345");
    assertThat(message.html())
        .doesNotContain("{{.")
        .doesNotContain("모먼스<script>")
        .contains("012345");
  }
}
