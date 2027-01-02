package works.momens.server.workspace.invitation.internal;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface WorkspaceInvitationVerificationRepository
    extends JpaRepository<WorkspaceInvitationVerification, UUID> {

  Optional<WorkspaceInvitationVerification> findByInvitationId(UUID invitationId);
}
