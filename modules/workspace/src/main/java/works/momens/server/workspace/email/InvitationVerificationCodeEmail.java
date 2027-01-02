package works.momens.server.workspace.email;

import java.time.Duration;

public record InvitationVerificationCodeEmail(
    String workspaceName, String recipientEmail, String code, Duration timeToLive) {}
