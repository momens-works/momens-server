package works.momens.server.workspace.invitation.internal;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.user.UserService;
import works.momens.server.workspace.core.WorkspaceReader;
import works.momens.server.workspace.email.InvitationEmailSender;
import works.momens.server.workspace.invitation.WorkspaceInvitationAcceptor;
import works.momens.server.workspace.invitation.WorkspaceInvitationReader;
import works.momens.server.workspace.invitation.WorkspaceInvitationVerificationCodeSender;
import works.momens.server.workspace.invitation.WorkspaceInvitationWriter;
import works.momens.server.workspace.membership.PendingInvitationRevoker;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceMembershipWriter;

@Configuration
class InvitationConfig {

  @Bean
  WorkspaceInvitationReader workspaceInvitationReader(WorkspaceInvitationRepository repository) {
    return new WorkspaceInvitationReaderImpl(repository, Clock.systemUTC());
  }

  @Bean
  WorkspaceInvitationWriter workspaceInvitationWriter(
      WorkspaceInvitationRepository repository,
      JdbcClient jdbcClient,
      TransactionTemplate transactionTemplate,
      WorkspaceReader workspaceReader,
      UserService userService,
      InvitationEmailSender emailSender) {
    return new WorkspaceInvitationWriterImpl(
        repository,
        new PendingInvitationUpserter(jdbcClient),
        transactionTemplate,
        workspaceReader,
        userService,
        emailSender,
        Clock.systemUTC());
  }

  @Bean
  PendingInvitationRevoker pendingInvitationRevoker(
      WorkspaceInvitationRepository repository, UserService userService) {
    return new PendingInvitationRevokerImpl(repository, userService, Clock.systemUTC());
  }

  @Bean
  AcceptableInvitationFinder acceptableInvitationFinder(
      WorkspaceInvitationRepository repository,
      WorkspaceMembershipReader membershipReader,
      WorkspaceReader workspaceReader,
      UserService userService) {
    return new AcceptableInvitationFinder(
        repository, membershipReader, workspaceReader, userService);
  }

  @Bean
  WorkspaceInvitationVerificationCodeSender workspaceInvitationVerificationCodeSender(
      WorkspaceInvitationRepository invitationRepository,
      WorkspaceInvitationVerificationRepository verificationRepository,
      AcceptableInvitationFinder invitationFinder,
      TransactionTemplate transactionTemplate,
      InvitationEmailSender emailSender) {
    return new WorkspaceInvitationVerificationCodeSenderImpl(
        invitationRepository,
        verificationRepository,
        invitationFinder,
        transactionTemplate,
        emailSender,
        Clock.systemUTC());
  }

  @Bean
  WorkspaceInvitationAcceptor workspaceInvitationAcceptor(
      WorkspaceInvitationRepository repository,
      WorkspaceInvitationVerificationRepository verificationRepository,
      AcceptableInvitationFinder invitationFinder,
      WorkspaceMembershipWriter membershipWriter,
      UserService userService,
      TransactionTemplate transactionTemplate) {
    return new WorkspaceInvitationAcceptorImpl(
        repository,
        verificationRepository,
        invitationFinder,
        membershipWriter,
        userService,
        transactionTemplate,
        Clock.systemUTC());
  }
}
