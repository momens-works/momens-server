package works.momens.server.workspace.invitation.internal;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.common.api.BusinessException;
import works.momens.server.workspace.email.EmailSendFailedException;
import works.momens.server.workspace.email.InvitationEmailSender;
import works.momens.server.workspace.email.InvitationVerificationCodeEmail;
import works.momens.server.workspace.invitation.InvitationErrorCode;
import works.momens.server.workspace.invitation.SendInvitationVerificationCodeCommand;
import works.momens.server.workspace.invitation.SentVerificationCode;
import works.momens.server.workspace.invitation.WorkspaceInvitationVerificationCodeSender;

/**
 * 워크스페이스 초대 수락에 필요한 인증번호 발송을 담당합니다.
 *
 * <p>동시 발송 요청으로 횟수 제한을 초과하지 않도록 메일 발송 전에 발송 횟수를 확정합니다. 메일 발송에 실패한 요청은 발송 횟수 제한에 포함하지 않습니다.
 *
 * <p>외부 메일 서비스의 응답을 기다리는 동안 DB 커넥션을 점유하지 않도록 인증번호 관리와 메일 발송의 트랜잭션 범위를 분리합니다.
 */
@RequiredArgsConstructor
class WorkspaceInvitationVerificationCodeSenderImpl
    implements WorkspaceInvitationVerificationCodeSender {

  private final WorkspaceInvitationRepository invitationRepository;
  private final WorkspaceInvitationVerificationRepository verificationRepository;
  private final AcceptableInvitationFinder invitationFinder;
  private final TransactionTemplate transactionTemplate;
  private final InvitationEmailSender emailSender;
  private final Clock clock;

  @Override
  public SentVerificationCode send(SendInvitationVerificationCodeCommand command) {
    IssuedCode issued = transactionTemplate.execute(status -> issueCode(command));
    try {
      emailSender.sendVerificationCode(issued.email());
    } catch (EmailSendFailedException e) {
      transactionTemplate.executeWithoutResult(
          status -> cancelSend(command.rawToken(), issued.codeHash()));
      throw new BusinessException(
          InvitationErrorCode.INVITATION_VERIFICATION_EMAIL_SEND_FAILED, Map.of());
    }
    return issued.sent();
  }

  private IssuedCode issueCode(SendInvitationVerificationCodeCommand command) {
    Instant now = clock.instant();
    WorkspaceInvitation invitation =
        invitationFinder.findForUpdate(command.userId(), command.rawToken(), now);
    WorkspaceInvitationVerification verification =
        verificationRepository
            .findByInvitationId(invitation.getId())
            .orElseGet(() ->
                new WorkspaceInvitationVerification(invitation.getId(), invitation.getTokenHash()));
    verification.resetIfTokenChanged(invitation.getTokenHash());
    requireSendable(verification, now);

    String code = InvitationVerificationCode.generate();
    String codeHash = InvitationVerificationCode.hash(command.rawToken(), code);
    verification.issueCode(command.userId(), codeHash, now);
    verificationRepository.save(verification);
    return new IssuedCode(
        new InvitationVerificationCodeEmail(
            invitationFinder.requireWorkspace(invitation.getWorkspaceId()).name(),
            invitation.getEmail(),
            code,
            WorkspaceInvitationVerification.CODE_TIME_TO_LIVE),
        codeHash,
        new SentVerificationCode(verification.getExpiresAt(), verification.getResendAvailableAt()));
  }

  private static void requireSendable(WorkspaceInvitationVerification verification, Instant now) {
    if (verification.isFailureLimitReached()) {
      throw new BusinessException(
          InvitationErrorCode.INVITATION_VERIFICATION_ATTEMPTS_EXCEEDED, Map.of());
    }
    if (verification.isSendLimitReached()) {
      throw new BusinessException(
          InvitationErrorCode.INVITATION_VERIFICATION_SEND_LIMIT_EXCEEDED, Map.of());
    }
    if (verification.isResendTooSoon(now)) {
      throw new BusinessException(
          InvitationErrorCode.INVITATION_VERIFICATION_RESEND_TOO_SOON,
          Map.of("resend_available_at", verification.getResendAvailableAt().toString()));
    }
  }

  /**
   * 메일 발송 중 관리자가 초대를 다시 보내면 기존 초대 링크는 무효화됩니다. 새로운 초대 링크에는 별도의 횟수 제한이 적용되므로 이전 링크의 발송 실패를 반영할 필요가
   * 없습니다.
   */
  private void cancelSend(String rawToken, String codeHash) {
    invitationRepository
        .findByTokenHash(InvitationToken.hash(rawToken))
        .flatMap(invitation -> verificationRepository.findByInvitationId(invitation.getId()))
        .ifPresent(verification -> verification.cancelSend(codeHash, clock.instant()));
  }

  private record IssuedCode(
      InvitationVerificationCodeEmail email, String codeHash, SentVerificationCode sent) {}
}
