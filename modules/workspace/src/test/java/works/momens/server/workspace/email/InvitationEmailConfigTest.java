package works.momens.server.workspace.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

class InvitationEmailConfigTest {

  @Test
  @DisplayName("provider가 resend면 RestClient 자동 구성 없이도 ResendEmailClient로 기동한다")
  void startsWithResendWithoutRestClientAutoConfiguration() {
    new ApplicationContextRunner()
        .withUserConfiguration(InvitationEmailConfig.class)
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

  @Test
  @DisplayName("provider가 resend면 ResendEmailClient는 컨텍스트의 RestClient.Builder로 만들어진다")
  void buildsResendClientFromContextRestClientBuilder() {
    AtomicInteger requestedBuilders = new AtomicInteger();
    new ApplicationContextRunner()
        .withUserConfiguration(InvitationEmailConfig.class)
        .withBean(
            RestClient.Builder.class,
            () -> {
              requestedBuilders.incrementAndGet();
              return RestClient.builder();
            },
            definition -> definition.setScope(BeanDefinition.SCOPE_PROTOTYPE))
        .withPropertyValues(
            "momens.workspace.invitation.email.provider=resend",
            "momens.workspace.invitation.email.accept-url=https://app.example.com/invite",
            "momens.workspace.invitation.email.from=invite@example.com",
            "momens.workspace.invitation.email.reply-to=reply@example.com",
            "momens.workspace.invitation.email.resend.api-key=test-key")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context.getBean(EmailClient.class)).isInstanceOf(ResendEmailClient.class);
          assertThat(requestedBuilders).hasValue(1);
        });
  }
}
