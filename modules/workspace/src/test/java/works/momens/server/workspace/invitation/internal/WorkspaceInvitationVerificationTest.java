package works.momens.server.workspace.invitation.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WorkspaceInvitationVerificationTest {

  private static final Instant NOW = Instant.parse("2027-01-03T00:00:00Z");

  @Test
  @DisplayName("인증번호는 발송 후 60초가 지나야 재발송할 수 있으며 초대 링크당 최대 5회까지 발송할 수 있다")
  void limitsResendIntervalAndCount() {
    WorkspaceInvitationVerification verification =
        new WorkspaceInvitationVerification(UUID.randomUUID(), "token-hash");
    UUID userId = UUID.randomUUID();

    verification.issueCode(userId, "code-hash", NOW);
    assertThat(verification.isResendTooSoon(NOW.plusSeconds(59))).isTrue();
    assertThat(verification.isResendTooSoon(NOW.plusSeconds(60))).isFalse();

    for (int sent = 2; sent <= 5; sent++) {
      assertThat(verification.isSendLimitReached()).isFalse();
      verification.issueCode(userId, "code-hash", NOW.plusSeconds(60L * sent));
    }
    assertThat(verification.isSendLimitReached()).isTrue();
  }

  @Test
  @DisplayName("인증번호를 재발송하더라도 입력 실패 횟수는 유지되며 새로운 초대 링크가 발급된 경우에만 초기화된다")
  void keepsFailureCountUntilInvitationTokenChanges() {
    WorkspaceInvitationVerification verification =
        new WorkspaceInvitationVerification(UUID.randomUUID(), "token-hash");
    UUID userId = UUID.randomUUID();
    verification.issueCode(userId, "code-hash", NOW);
    for (int failed = 0; failed < 10; failed++) {
      verification.verify("wrong-hash");
    }

    verification.resetIfTokenChanged("token-hash");
    verification.issueCode(userId, "new-code-hash", NOW.plusSeconds(60));
    assertThat(verification.isFailureLimitReached()).isTrue();

    verification.resetIfTokenChanged("new-token-hash");
    assertThat(verification.isFailureLimitReached()).isFalse();
  }

  @Test
  @DisplayName("발송 후 10분이 지난 인증번호는 사용할 수 없다")
  void rejectsExpiredCode() {
    WorkspaceInvitationVerification verification =
        new WorkspaceInvitationVerification(UUID.randomUUID(), "token-hash");
    UUID userId = UUID.randomUUID();
    verification.issueCode(userId, "code-hash", NOW);

    assertThat(verification.isUsableBy(userId, "token-hash", NOW.plusSeconds(599))).isTrue();
    assertThat(verification.isUsableBy(userId, "token-hash", NOW.plusSeconds(600))).isFalse();
  }

  @Test
  @DisplayName("인증번호는 발급 대상 사용자와 발급 당시의 초대 링크에 대해서만 유효하다")
  void rejectsOtherUserOrInvitationToken() {
    WorkspaceInvitationVerification verification =
        new WorkspaceInvitationVerification(UUID.randomUUID(), "token-hash");
    UUID userId = UUID.randomUUID();
    verification.issueCode(userId, "code-hash", NOW);

    assertThat(verification.isUsableBy(UUID.randomUUID(), "token-hash", NOW)).isFalse();
    assertThat(verification.isUsableBy(userId, "new-token-hash", NOW)).isFalse();
  }
}
