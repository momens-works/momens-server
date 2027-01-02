package works.momens.server.workspace.invitation;

import java.util.UUID;

public record SendInvitationVerificationCodeCommand(UUID userId, String rawToken) {

  public SendInvitationVerificationCodeCommand {
    rawToken = rawToken == null ? "" : rawToken.trim();
  }
}
