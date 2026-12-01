package works.momens.server.workspace.email;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

class InvitationEmailConfigTest {

  @Test
  @DisplayName("provider가 resend면 ResendEmailClient로 기동한다")
  void startsWithResend() {
    new ApplicationContextRunner()
        .withUserConfiguration(InvitationEmailConfig.class)
        .withBean(RestClient.Builder.class, RestClient::builder)
        .withPropertyValues(
            "momens.workspace.invitation.email.provider=resend",
            "momens.workspace.invitation.email.accept-url=https://app.example.com/invite",
            "momens.workspace.invitation.email.from=invite@example.com",
            "momens.workspace.invitation.email.reply-to=reply@example.com",
            "momens.workspace.invitation.email.resend.api-key=test-key")
        .run(context -> {
          assertThat(context).hasNotFailed().hasSingleBean(EmailClient.class);
          assertThat(context.getBean(EmailClient.class)).isInstanceOf(ResendEmailClient.class);
        });
  }
}
