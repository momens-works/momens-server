package works.momens.server.workspace.invitation.internal;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.user.UserService;
import works.momens.server.workspace.membership.PendingInvitationRevoker;

@RequiredArgsConstructor
class PendingInvitationRevokerImpl implements PendingInvitationRevoker {

  private final WorkspaceInvitationRepository repository;
  private final UserService userService;
  private final Clock clock;

  @Override
  @Transactional
  public void revokePending(UUID workspaceId, UUID inviteeUserId, UUID revokerUserId) {
    userService
        .getProfiles(List.of(inviteeUserId))
        .forEach(invitee ->
            repository.revokePendingOfInvitee(
                workspaceId,
                inviteeUserId,
                WorkspaceInvitationWriterImpl.normalizeEmail(invitee.email()),
                revokerUserId,
                clock.instant()));
  }

  @Override
  @Transactional
  public void revokeAllPending(UUID inviteeUserId) {
    String email = userService.getProfile(inviteeUserId).email();
    repository.revokeAllPendingOfInvitee(
        inviteeUserId,
        WorkspaceInvitationWriterImpl.normalizeEmail(email),
        inviteeUserId,
        clock.instant());
  }
}
