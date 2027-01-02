package works.momens.server.workspace.invitation.internal;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.common.api.BusinessException;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;
import works.momens.server.workspace.core.WorkspaceDetail;
import works.momens.server.workspace.invitation.AcceptInvitationCommand;
import works.momens.server.workspace.invitation.AcceptedInvitation;
import works.momens.server.workspace.invitation.InvitationErrorCode;
import works.momens.server.workspace.invitation.WorkspaceInvitationAcceptor;
import works.momens.server.workspace.membership.AddMembershipCommand;
import works.momens.server.workspace.membership.AssignableWorkspaceRole;
import works.momens.server.workspace.membership.MembershipErrorCode;
import works.momens.server.workspace.membership.WorkspaceMembershipDetail;
import works.momens.server.workspace.membership.WorkspaceMembershipWriter;
import works.momens.server.workspace.membership.WorkspaceRole;

/** 워크스페이스 초대 수락 기능을 구현합니다. */
class WorkspaceInvitationAcceptorImpl implements WorkspaceInvitationAcceptor {

  private final WorkspaceInvitationRepository repository;
  private final WorkspaceInvitationVerificationRepository verificationRepository;
  private final AcceptableInvitationFinder invitationFinder;
  private final WorkspaceMembershipWriter membershipWriter;
  private final UserService userService;
  private final TransactionTemplate transactionTemplate;
  private final Clock clock;

  WorkspaceInvitationAcceptorImpl(
      WorkspaceInvitationRepository repository,
      WorkspaceInvitationVerificationRepository verificationRepository,
      AcceptableInvitationFinder invitationFinder,
      WorkspaceMembershipWriter membershipWriter,
      UserService userService,
      TransactionTemplate transactionTemplate,
      Clock clock) {
    this.repository = repository;
    this.verificationRepository = verificationRepository;
    this.invitationFinder = invitationFinder;
    this.membershipWriter = membershipWriter;
    this.userService = userService;
    this.transactionTemplate = transactionTemplate;
    this.clock = clock;
  }

  @Override
  public AcceptedInvitation accept(AcceptInvitationCommand command) {
    return transactionTemplate
        .execute(status -> tryAccept(command))
        .orElseThrow(() ->
            new BusinessException(
                InvitationErrorCode.INVITATION_VERIFICATION_CODE_INVALID, Map.of()));
  }

  /**
   * 초대 수락에 실패하더라도 인증번호 입력 실패 횟수는 유지되어야 합니다. 트랜잭션 롤백으로 횟수 제한을 우회할 수 없도록 입력 실패 횟수의 저장을 보장한 뒤 오류를
   * 반환합니다.
   */
  private Optional<AcceptedInvitation> tryAccept(AcceptInvitationCommand command) {
    Instant now = clock.instant();
    WorkspaceInvitation invitation =
        invitationFinder.findForUpdate(command.userId(), command.rawToken(), now);
    UserProfile user = userService.getProfile(command.userId());
    if (!WorkspaceInvitationWriterImpl.normalizeEmail(user.email()).equals(invitation.getEmail())
        && !verifyCode(command, invitation, now)) {
      return Optional.empty();
    }

    WorkspaceRole role =
        AssignableWorkspaceRole.from(invitation.getRole())
            .map(AssignableWorkspaceRole::workspaceRole)
            .orElseThrow(() ->
                new BusinessException(
                    MembershipErrorCode.WORKSPACE_INVALID_ROLE,
                    Map.of("role", invitation.getRole())));
    invitation.markAccepted(user.id(), now);
    repository.flush();

    WorkspaceDetail workspace = invitationFinder.requireWorkspace(invitation.getWorkspaceId());
    WorkspaceMembershipDetail membership =
        membershipWriter
            .addIfAbsent(new AddMembershipCommand(invitation.getWorkspaceId(), user.id(), role))
            .orElseThrow(() -> AcceptableInvitationFinder.alreadyMember(user.id(), workspace));
    return Optional.of(new AcceptedInvitation(workspace, membership));
  }

  private boolean verifyCode(
      AcceptInvitationCommand command, WorkspaceInvitation invitation, Instant now) {
    if (command.verificationCode().isEmpty()) {
      throw new BusinessException(
          InvitationErrorCode.INVITATION_EMAIL_MISMATCH,
          Map.of("masked_email", InvitationEmailMask.mask(invitation.getEmail())));
    }
    WorkspaceInvitationVerification verification =
        verificationRepository
            .findByInvitationId(invitation.getId())
            .filter(found -> found.isUsableBy(command.userId(), invitation.getTokenHash(), now))
            .orElseThrow(() ->
                new BusinessException(
                    InvitationErrorCode.INVITATION_VERIFICATION_CODE_EXPIRED, Map.of()));
    if (verification.isFailureLimitReached()) {
      throw new BusinessException(
          InvitationErrorCode.INVITATION_VERIFICATION_ATTEMPTS_EXCEEDED, Map.of());
    }
    return verification.verify(
        InvitationVerificationCode.hash(command.rawToken(), command.verificationCode()));
  }
}
