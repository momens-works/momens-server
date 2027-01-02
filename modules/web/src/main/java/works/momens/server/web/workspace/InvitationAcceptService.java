package works.momens.server.web.workspace;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;
import works.momens.server.web.workspace.dto.response.AcceptInvitationResponse;
import works.momens.server.web.workspace.dto.response.SendInvitationVerificationCodeResponse;
import works.momens.server.web.workspace.dto.response.WorkspaceMemberResponse;
import works.momens.server.web.workspace.dto.response.WorkspaceResponse;
import works.momens.server.workspace.invitation.AcceptInvitationCommand;
import works.momens.server.workspace.invitation.AcceptedInvitation;
import works.momens.server.workspace.invitation.SendInvitationVerificationCodeCommand;
import works.momens.server.workspace.invitation.SentVerificationCode;
import works.momens.server.workspace.invitation.WorkspaceInvitationAcceptor;
import works.momens.server.workspace.invitation.WorkspaceInvitationVerificationCodeSender;

@Service
@RequiredArgsConstructor
class InvitationAcceptService {

  private final WorkspaceInvitationAcceptor workspaceInvitationAcceptor;
  private final WorkspaceInvitationVerificationCodeSender verificationCodeSender;
  private final UserService userService;

  AcceptInvitationResponse accept(UUID userId, String token, String verificationCode) {
    AcceptedInvitation accepted =
        workspaceInvitationAcceptor.accept(
            new AcceptInvitationCommand(userId, token, verificationCode));
    UserProfile profile = userService.getProfile(userId);
    WorkspaceMemberView view =
        new WorkspaceMemberView(
            profile.id(),
            profile.email(),
            profile.name(),
            profile.visibleAvatarUrl(),
            accepted.membership().role(),
            accepted.membership().createdAt(),
            accepted.membership().updatedAt());
    return new AcceptInvitationResponse(
        WorkspaceResponse.from(accepted.workspace()), WorkspaceMemberResponse.from(view));
  }

  SendInvitationVerificationCodeResponse sendVerificationCode(UUID userId, String token) {
    SentVerificationCode sent =
        verificationCodeSender.send(new SendInvitationVerificationCodeCommand(userId, token));
    return new SendInvitationVerificationCodeResponse(sent.expiresAt(), sent.resendAvailableAt());
  }
}
