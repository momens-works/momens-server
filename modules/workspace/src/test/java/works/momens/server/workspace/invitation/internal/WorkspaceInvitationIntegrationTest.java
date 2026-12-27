package works.momens.server.workspace.invitation.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.AvatarPreference;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;
import works.momens.server.workspace.WorkspaceSeedSql;
import works.momens.server.workspace.core.WorkspaceDetail;
import works.momens.server.workspace.core.WorkspaceReader;
import works.momens.server.workspace.email.EmailSendFailedException;
import works.momens.server.workspace.email.InvitationEmail;
import works.momens.server.workspace.email.InvitationEmailSender;
import works.momens.server.workspace.invitation.AcceptInvitationCommand;
import works.momens.server.workspace.invitation.CreateInvitationCommand;
import works.momens.server.workspace.invitation.InvitationErrorCode;
import works.momens.server.workspace.invitation.InvitationStatus;
import works.momens.server.workspace.invitation.ResendInvitationCommand;
import works.momens.server.workspace.invitation.RevokeInvitationCommand;
import works.momens.server.workspace.invitation.WorkspaceInvitationAcceptor;
import works.momens.server.workspace.invitation.WorkspaceInvitationDetail;
import works.momens.server.workspace.invitation.WorkspaceInvitationWriter;
import works.momens.server.workspace.membership.AddMembershipCommand;
import works.momens.server.workspace.membership.AssignableWorkspaceRole;
import works.momens.server.workspace.membership.MembershipErrorCode;
import works.momens.server.workspace.membership.WorkspaceMembershipDetail;
import works.momens.server.workspace.membership.WorkspaceMembershipWriter;
import works.momens.server.workspace.membership.WorkspaceRole;

/**
 * 초대 생성에서 이메일 형식을 검사하는지, 초대 생성과 수락에서 기존 멤버를 판정하는 시점과, 메일 발송 결과에 따라 현재 링크의 발송 시각을 기록하거나 비우는지를 검증합니다.
 *
 * <p>워크스페이스 조회와 멤버십 저장은 다른 하위 도메인의 public API이므로 {@code @MockitoBean}으로 교체합니다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, InvitationConfig.class})
class WorkspaceInvitationIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final String EMAIL = "hong@momens.works";

  @Autowired private WorkspaceInvitationWriter invitationWriter;
  @Autowired private WorkspaceInvitationAcceptor invitationAcceptor;
  @Autowired private PlatformTransactionManager transactionManager;
  @Autowired private TestEntityManager entityManager;
  @Autowired private JdbcTemplate jdbcTemplate;

  @MockitoSpyBean private WorkspaceInvitationRepository invitationRepository;

  @MockitoBean private WorkspaceReader workspaceReader;
  @MockitoBean private WorkspaceMembershipWriter membershipWriter;
  @MockitoBean private UserService userService;
  @MockitoBean private InvitationEmailSender emailSender;

  @Test
  @DisplayName("초대 생성은 기존 멤버를 판정하지 않고, 수락은 수락한 사용자 ID로 멤버십을 추가한다")
  void acceptAddsMembershipByAcceptingUserId() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "invite-accept");
    UUID inviterId = WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works");
    UUID inviteeId = WorkspaceSeedSql.insertUser(entityManager, EMAIL);
    stubWorkspace(workspaceId);
    stubProfile(inviterId, "admin@momens.works");
    stubProfile(inviteeId, EMAIL);
    when(membershipWriter.addIfAbsent(any()))
        .thenReturn(
            Optional.of(
                new WorkspaceMembershipDetail(inviteeId, "member", Instant.now(), Instant.now())));

    WorkspaceInvitationDetail invitation = create(workspaceId, inviterId);
    invitationAcceptor.accept(new AcceptInvitationCommand(inviteeId, sentToken()));

    assertThat(invitation.status()).isEqualTo(InvitationStatus.PENDING);
    verify(membershipWriter)
        .addIfAbsent(new AddMembershipCommand(workspaceId, inviteeId, WorkspaceRole.MEMBER));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @MethodSource("malformedEmails")
  @DisplayName("이메일 형식이 아닌 주소로 초대하면 INVITATION_INVALID_EMAIL을 던지고 저장하거나 발송하지 않는다")
  void createRejectsMalformedEmail(String email) {
    assertThatThrownBy(() ->
            invitationWriter.create(
                new CreateInvitationCommand(
                    UUID.randomUUID(), UUID.randomUUID(), email, AssignableWorkspaceRole.MEMBER)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(InvitationErrorCode.INVITATION_INVALID_EMAIL);
    assertThat(invitationRepository.count()).isZero();
    verify(emailSender, never()).send(any());
  }

  static Stream<String> malformedEmails() {
    return Stream.of(
        "   ",
        "<hong@momens.works>",
        "홍길동 <hong@momens.works>",
        "hong@momens.works;",
        "hong@momens.works, kim@momens.works",
        "hong",
        "hong@",
        "@momens.works",
        "hong@@momens.works",
        "hong@momens..works",
        "h".repeat(242) + "@momens.works",
        "hong@" + "a.".repeat(5000) + "works");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "'  Hong@Momens.Works '|hong@momens.works",
        "hong+tag@momens.works|hong+tag@momens.works",
        "first.last@sub.momens.co.kr|first.last@sub.momens.co.kr"
      })
  @DisplayName("형식에 맞는 주소는 앞뒤 공백을 지우고 소문자로 바꿔 초대한다")
  void createAcceptsValidEmail(String input, String expected) {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "invite-valid");
    UUID inviterId = WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works");
    stubWorkspace(workspaceId);
    stubProfile(inviterId, "admin@momens.works");

    WorkspaceInvitationDetail invitation =
        invitationWriter.create(
            new CreateInvitationCommand(
                workspaceId, inviterId, input, AssignableWorkspaceRole.MEMBER));

    assertThat(invitation.email()).isEqualTo(expected);
  }

  @Test
  @DisplayName("254자인 주소는 초대한다")
  void createAcceptsEmailAtMaxLength() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "invite-max-length");
    UUID inviterId = WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works");
    stubWorkspace(workspaceId);
    stubProfile(inviterId, "admin@momens.works");
    String email = "h".repeat(241) + "@momens.works";

    WorkspaceInvitationDetail invitation =
        invitationWriter.create(
            new CreateInvitationCommand(
                workspaceId, inviterId, email, AssignableWorkspaceRole.MEMBER));

    assertThat(invitation.email()).isEqualTo(email);
  }

  /**
   * 수락이 실패하면 초대 수락 상태 반영이 롤백되는지 확인합니다. 롤백을 확인하려면 수락이 독립 트랜잭션에서 실행되어야 하므로 테스트 메서드는
   * 비트랜잭션(NOT_SUPPORTED)으로 두고, 준비한 행은 직접 정리합니다.
   */
  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName("멤버십 추가가 거부되면 WORKSPACE_MEMBER_ALREADY_EXISTS를 던지고 초대는 대기 상태로 남는다")
  void rejectedMembershipKeepsInvitationPending() {
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    UUID workspaceId =
        tx.execute(status -> WorkspaceSeedSql.insertWorkspace(entityManager, "invite-member"));
    UUID inviterId =
        tx.execute(status -> WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works"));
    UUID inviteeId = tx.execute(status -> WorkspaceSeedSql.insertUser(entityManager, EMAIL));
    try {
      stubWorkspace(workspaceId);
      stubProfile(inviterId, "admin@momens.works");
      stubProfile(inviteeId, EMAIL);
      when(membershipWriter.addIfAbsent(any())).thenReturn(Optional.empty());
      WorkspaceInvitationDetail invitation = create(workspaceId, inviterId);

      assertThatThrownBy(
              () -> invitationAcceptor.accept(new AcceptInvitationCommand(inviteeId, sentToken())))
          .isInstanceOf(BusinessException.class)
          .extracting(e -> ((BusinessException) e).getErrorCode())
          .isEqualTo(MembershipErrorCode.WORKSPACE_MEMBER_ALREADY_EXISTS);
      String stored =
          tx.execute(
              status -> invitationRepository.findById(invitation.id()).orElseThrow().getStatus());
      assertThat(stored).isEqualTo(InvitationStatus.PENDING.value());
    } finally {
      tx.executeWithoutResult(status -> {
        entityManager
            .getEntityManager()
            .createNativeQuery("DELETE FROM workspaces WHERE id = ?1")
            .setParameter(1, workspaceId)
            .executeUpdate();
        entityManager
            .getEntityManager()
            .createNativeQuery("DELETE FROM users WHERE id IN (?1, ?2)")
            .setParameter(1, inviterId)
            .setParameter(2, inviteeId)
            .executeUpdate();
      });
    }
  }

  /**
   * 메일 발송이 실패해도 토큰 교체와 발송 시각 비우기가 커밋되어 남는지 확인합니다. Writer가 이 저장 구간을 메일 발송과 같은 트랜잭션으로 묶으면 실패와 함께
   * 롤백되므로, 테스트 메서드는 비트랜잭션(NOT_SUPPORTED)으로 두고 준비한 행은 직접 정리합니다.
   */
  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName("보낸 적 있는 초대를 다시 초대하다 메일이 실패하면 발송 시각을 비운 상태로 커밋한다")
  void reinviteWithFailedEmailClearsLastSentAt() {
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    UUID workspaceId =
        tx.execute(status -> WorkspaceSeedSql.insertWorkspace(entityManager, "invite-reinvite"));
    UUID inviterId =
        tx.execute(status -> WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works"));
    try {
      stubWorkspace(workspaceId);
      stubProfile(inviterId, "admin@momens.works");
      WorkspaceInvitationDetail sent = create(workspaceId, inviterId);
      assertThat(sent.lastSentAt()).isNotNull();
      failNextEmail();

      assertEmailSendFailed(() -> create(workspaceId, inviterId));

      Instant stored =
          tx.execute(
              status -> invitationRepository.findById(sent.id()).orElseThrow().getLastSentAt());
      assertThat(stored).isNull();
    } finally {
      tx.executeWithoutResult(status -> {
        entityManager
            .getEntityManager()
            .createNativeQuery("DELETE FROM workspaces WHERE id = ?1")
            .setParameter(1, workspaceId)
            .executeUpdate();
        entityManager
            .getEntityManager()
            .createNativeQuery("DELETE FROM users WHERE id = ?1")
            .setParameter(1, inviterId)
            .executeUpdate();
      });
    }
  }

  @Test
  @DisplayName("Resend하다 메일이 실패하면 발송 시각을 비우고, 다시 Resend가 성공하면 발송 시각을 기록한다")
  void resendWithFailedEmailClearsLastSentAtUntilNextSuccess() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "invite-resend");
    UUID inviterId = WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works");
    stubWorkspace(workspaceId);
    stubProfile(inviterId, "admin@momens.works");
    WorkspaceInvitationDetail sent = create(workspaceId, inviterId);
    assertThat(sent.lastSentAt()).isNotNull();
    ResendInvitationCommand resend = new ResendInvitationCommand(workspaceId, sent.id(), inviterId);
    failNextEmail();

    assertEmailSendFailed(() -> invitationWriter.resend(resend));
    assertThat(storedLastSentAt(sent.id())).isNull();

    WorkspaceInvitationDetail resent = invitationWriter.resend(resend);
    assertThat(resent.lastSentAt()).isNotNull();
    assertThat(storedLastSentAt(sent.id())).isNotNull();
  }

  @Test
  @DisplayName("초대한 사용자가 탈퇴했으면 Resend 메일에 다시 보낸 사용자를 표시한다")
  void resendShowsRequesterWhenInviterIsDeleted() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "invite-resend-deleted");
    UUID inviterId = WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works");
    UUID requesterId = WorkspaceSeedSql.insertUser(entityManager, "owner@momens.works");
    stubWorkspace(workspaceId);
    stubProfile(inviterId, "admin@momens.works");
    stubProfile(requesterId, "owner@momens.works");
    UUID invitationId = create(workspaceId, inviterId).id();
    when(userService.getProfile(inviterId))
        .thenReturn(
            new UserProfile(
                inviterId,
                null,
                null,
                null,
                null,
                AvatarPreference.PHOTO,
                Instant.now(),
                Instant.now(),
                true));

    invitationWriter.resend(new ResendInvitationCommand(workspaceId, invitationId, requesterId));

    ArgumentCaptor<InvitationEmail> email = ArgumentCaptor.forClass(InvitationEmail.class);
    verify(emailSender, times(2)).send(email.capture());
    assertThat(email.getValue().inviterEmail()).isEqualTo("owner@momens.works");
  }

  @Test
  @DisplayName("Resend 메일을 보내는 사이 다른 Resend가 토큰을 바꾸면, 먼저 보낸 메일이 성공해도 발송 시각을 기록하지 않는다")
  void resendDoesNotMarkSentWhenTokenRotatedDuringSend() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "invite-resend-race");
    UUID inviterId = WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works");
    stubWorkspace(workspaceId);
    stubProfile(inviterId, "admin@momens.works");
    WorkspaceInvitationDetail sent = create(workspaceId, inviterId);
    ResendInvitationCommand resend = new ResendInvitationCommand(workspaceId, sent.id(), inviterId);
    doAnswer(
            invocation -> {
              assertEmailSendFailed(() -> invitationWriter.resend(resend));
              return null;
            })
        .doThrow(new EmailSendFailedException("send failed", null))
        .when(emailSender)
        .send(any());

    WorkspaceInvitationDetail firstResend = invitationWriter.resend(resend);

    assertThat(firstResend.lastSentAt()).isNull();
    assertThat(storedLastSentAt(sent.id())).isNull();
  }

  @Test
  @DisplayName("폐기하면 폐기한 사용자를 기록하고, 폐기한 초대를 Resend하면 그 기록을 비운다")
  void revokeRecordsRevokerUntilResend() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "invite-revoke");
    UUID inviterId = WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works");
    UUID revokerId = WorkspaceSeedSql.insertUser(entityManager, "owner@momens.works");
    stubWorkspace(workspaceId);
    stubProfile(inviterId, "admin@momens.works");
    WorkspaceInvitationDetail sent = create(workspaceId, inviterId);

    WorkspaceInvitationDetail revoked =
        invitationWriter.revoke(new RevokeInvitationCommand(workspaceId, sent.id(), revokerId));

    assertThat(revoked.status()).isEqualTo(InvitationStatus.REVOKED);
    assertThat(revoked.revokedByUserId()).isEqualTo(revokerId);
    assertThat(revoked.inviterId()).isEqualTo(inviterId);

    WorkspaceInvitationDetail resent =
        invitationWriter.resend(new ResendInvitationCommand(workspaceId, sent.id(), inviterId));

    assertThat(resent.status()).isEqualTo(InvitationStatus.PENDING);
    assertThat(resent.revokedAt()).isNull();
    assertThat(resent.revokedByUserId()).isNull();
  }

  @Test
  @DisplayName("이미 폐기된 초대를 다시 폐기하면 처음 폐기한 사용자와 시각, 수정 시각을 그대로 반환한다")
  void revokeAgainKeepsFirstRevoker() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "invite-revoke-again");
    UUID inviterId = WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works");
    UUID secondRevokerId = WorkspaceSeedSql.insertUser(entityManager, "owner@momens.works");
    stubWorkspace(workspaceId);
    stubProfile(inviterId, "admin@momens.works");
    WorkspaceInvitationDetail sent = create(workspaceId, inviterId);
    WorkspaceInvitationDetail first =
        invitationWriter.revoke(new RevokeInvitationCommand(workspaceId, sent.id(), inviterId));

    WorkspaceInvitationDetail second =
        invitationWriter.revoke(
            new RevokeInvitationCommand(workspaceId, sent.id(), secondRevokerId));

    assertThat(second.status()).isEqualTo(InvitationStatus.REVOKED);
    assertThat(second.revokedByUserId()).isEqualTo(inviterId);
    assertThat(second.revokedAt()).isEqualTo(first.revokedAt());
    assertThat(second.updatedAt()).isEqualTo(first.updatedAt());
  }

  /**
   * 폐기 UPDATE가 끝난 직후 다른 트랜잭션에서 Resend를 시작합니다. Resend가 먼저 커밋되거나 폐기 트랜잭션의 행 lock을 기다리는 상태가 된 뒤에 폐기를
   * 이어서 실행합니다. 두 트랜잭션이 실제로 커밋되어야 하므로 비트랜잭션(NOT_SUPPORTED)으로 두고, 준비한 행은 직접 정리합니다.
   */
  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName("이미 폐기된 초대를 다시 폐기하는 사이 Resend가 겹쳐도 수락된 초대로 응답하지 않는다")
  void revokeAgainDuringResendIsNotReportedAsAccepted() throws Exception {
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    UUID workspaceId =
        tx.execute(status -> WorkspaceSeedSql.insertWorkspace(entityManager, "invite-revoke-race"));
    UUID inviterId =
        tx.execute(status -> WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works"));
    UUID secondRevokerId =
        tx.execute(status -> WorkspaceSeedSql.insertUser(entityManager, "owner@momens.works"));
    try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
      stubWorkspace(workspaceId);
      stubProfile(inviterId, "admin@momens.works");
      UUID invitationId = create(workspaceId, inviterId).id();
      invitationWriter.revoke(new RevokeInvitationCommand(workspaceId, invitationId, inviterId));
      AtomicReference<Future<WorkspaceInvitationDetail>> resend = new AtomicReference<>();
      doAnswer(
              invocation -> {
                Object updated = callRealRepository(invocation);
                int revokerPid =
                    jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
                resend.set(
                    executor.submit(() ->
                        invitationWriter.resend(
                            new ResendInvitationCommand(workspaceId, invitationId, inviterId))));
                awaitDoneOrBlockedBy(resend.get(), revokerPid);
                return updated;
              })
          .when(invitationRepository)
          .revoke(any(), any(), any());

      WorkspaceInvitationDetail revoked =
          invitationWriter.revoke(
              new RevokeInvitationCommand(workspaceId, invitationId, secondRevokerId));

      assertThat(revoked.status()).isEqualTo(InvitationStatus.REVOKED);
      assertThat(revoked.revokedByUserId()).isEqualTo(inviterId);
      assertThat(resend.get().get(10, TimeUnit.SECONDS).status())
          .isEqualTo(InvitationStatus.PENDING);
    } finally {
      jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
      jdbcTemplate.update("DELETE FROM users WHERE id IN (?, ?)", inviterId, secondRevokerId);
    }
  }

  @Test
  @DisplayName("폐기를 처리하는 사이 초대가 수락되면 INVITATION_ALREADY_ACCEPTED를 던진다")
  void revokeRejectsInvitationAcceptedDuringRevoke() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "invite-revoke-accepted");
    UUID inviterId = WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works");
    stubWorkspace(workspaceId);
    stubProfile(inviterId, "admin@momens.works");
    UUID invitationId = create(workspaceId, inviterId).id();
    doAnswer(
            invocation -> {
              jdbcTemplate.update(
                  "UPDATE workspace_invitations SET status = 'accepted', accepted_at = NOW() WHERE id = ?",
                  invitationId);
              return callRealRepository(invocation);
            })
        .when(invitationRepository)
        .revoke(any(), any(), any());

    assertThatThrownBy(() ->
            invitationWriter.revoke(
                new RevokeInvitationCommand(workspaceId, invitationId, inviterId)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(InvitationErrorCode.INVITATION_ALREADY_ACCEPTED);
  }

  @Test
  @DisplayName(
      "폐기된 초대와 같은 이메일의 새 초대가 대기 중이면, 폐기된 초대의 Resend는 INVITATION_ALREADY_PENDING을 던지고 메일을 보내지 않는다")
  void resendRejectsRevokedInvitationWhenAnotherIsPending() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "invite-resend-revoked");
    UUID inviterId = WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works");
    stubWorkspace(workspaceId);
    stubProfile(inviterId, "admin@momens.works");
    UUID revokedId = create(workspaceId, inviterId).id();
    invitationWriter.revoke(new RevokeInvitationCommand(workspaceId, revokedId, inviterId));
    create(workspaceId, inviterId);

    assertThatThrownBy(() ->
            invitationWriter.resend(new ResendInvitationCommand(workspaceId, revokedId, inviterId)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(InvitationErrorCode.INVITATION_ALREADY_PENDING);
    verify(emailSender, times(2)).send(any());
  }

  /**
   * Spring Data repository는 프록시여서 spy에서 callRealMethod()를 쓸 수 없으므로, 실제 repository로 위임하는 기본 응답을
   * 호출합니다.
   */
  private static Object callRealRepository(InvocationOnMock invocation) throws Throwable {
    return mockingDetails(invocation.getMock())
        .getMockCreationSettings()
        .getDefaultAnswer()
        .answer(invocation);
  }

  /** pg_stat_activity는 트랜잭션 안에서 처음 읽은 값을 유지하므로, 매번 새 트랜잭션에서 조회합니다. */
  private void awaitDoneOrBlockedBy(Future<?> task, int pid) throws InterruptedException {
    TransactionTemplate newTransaction = new TransactionTemplate(transactionManager);
    newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (System.nanoTime() < deadline) {
      Integer blocked =
          newTransaction.execute(status ->
              jdbcTemplate.queryForObject(
                  "SELECT count(*) FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))",
                  Integer.class,
                  pid));
      if (task.isDone() || blocked > 0) {
        return;
      }
      Thread.sleep(20);
    }
    throw new AssertionError("resend neither finished nor reached the invitation row lock");
  }

  private WorkspaceInvitationDetail create(UUID workspaceId, UUID inviterId) {
    return invitationWriter.create(
        new CreateInvitationCommand(workspaceId, inviterId, EMAIL, AssignableWorkspaceRole.MEMBER));
  }

  private String sentToken() {
    ArgumentCaptor<InvitationEmail> email = ArgumentCaptor.forClass(InvitationEmail.class);
    verify(emailSender).send(email.capture());
    return email.getValue().rawToken();
  }

  private void failNextEmail() {
    doThrow(new EmailSendFailedException("send failed", null))
        .doNothing()
        .when(emailSender)
        .send(any());
  }

  private void assertEmailSendFailed(Runnable action) {
    assertThatThrownBy(action::run)
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(InvitationErrorCode.INVITATION_EMAIL_SEND_FAILED);
  }

  private Instant storedLastSentAt(UUID invitationId) {
    entityManager.flush();
    entityManager.clear();
    return invitationRepository.findById(invitationId).orElseThrow().getLastSentAt();
  }

  private void stubWorkspace(UUID workspaceId) {
    when(workspaceReader.findById(workspaceId))
        .thenReturn(
            Optional.of(
                new WorkspaceDetail(
                    workspaceId, "모멘스", "momens", null, Instant.now(), Instant.now())));
  }

  private void stubProfile(UUID userId, String email) {
    when(userService.getProfile(userId))
        .thenReturn(
            new UserProfile(
                userId,
                email,
                "홍길동",
                null,
                null,
                AvatarPreference.PHOTO,
                Instant.now(),
                Instant.now(),
                false));
  }
}
