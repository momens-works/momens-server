package works.momens.server.accountdeletion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.auth.MobileAuthService;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.ErrorCode;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.notification.PushUserDataCleaner;
import works.momens.server.user.UserDeleter;
import works.momens.server.user.UserErrorCode;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;
import works.momens.server.workspace.core.WorkspaceErrorCode;
import works.momens.server.workspace.invitation.AcceptInvitationCommand;
import works.momens.server.workspace.invitation.WorkspaceInvitationAcceptor;
import works.momens.server.workspace.membership.AddMembershipCommand;
import works.momens.server.workspace.membership.MembershipErrorCode;
import works.momens.server.workspace.membership.RemoveMembershipCommand;
import works.momens.server.workspace.membership.TransferOwnershipCommand;
import works.momens.server.workspace.membership.WorkspaceMembershipWriter;
import works.momens.server.workspace.membership.WorkspaceRole;

/** 탈퇴가 모든 모듈의 데이터를 한 트랜잭션으로 정리하는지, 동시에 들어온 요청과 겹쳐도 안전한지 실제 PostgreSQL로 검증합니다. */
@SpringBootTest
@AutoConfigureMockMvc
class AccountDeletionIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenTestFactory accessTokens;
  @Autowired private MobileAuthService mobileAuthService;
  @Autowired private AccountDeletion accountDeletion;
  @Autowired private UserDeleter userDeleter;
  @Autowired private UserService userService;
  @Autowired private WorkspaceMembershipWriter workspaceMembershipWriter;
  @Autowired private WorkspaceInvitationAcceptor invitationAcceptor;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private PlatformTransactionManager transactionManager;
  @MockitoSpyBean private PushUserDataCleaner pushUserDataCleaner;

  @Test
  @DisplayName("탈퇴하면 개인정보와 접근 권한을 지우고 태스크의 담당자와 상태는 그대로 둔다")
  void deletesAccountAcrossModules() throws Exception {
    UUID userId = user();
    UUID teammate = user();
    UUID soleWorkspace = workspace(userId);
    UUID teamWorkspace = workspace(teammate);
    addMember(teamWorkspace, userId, "member");
    UUID invitationId = pendingInvitation(teamWorkspace, userId);
    UUID taskId = task(teamWorkspace, userId);
    insertAccessData(userId, teamWorkspace);
    insertAccessData(teammate, teamWorkspace);

    deleteAccount(userId, soleWorkspace).andExpect(status().isNoContent());

    UserProfile deleted = userService.getProfile(userId);
    assertThat(deleted.deleted()).isTrue();
    assertThat(deleted.name()).isNull();
    assertThat(deleted.email()).isNull();
    assertThat(workspaceExists(soleWorkspace)).isFalse();
    assertThat(
            count(
                "SELECT count(*) FROM outbox_events WHERE workspace_id = ?"
                    + " AND event_type = 'workspace.deleted'",
                soleWorkspace))
        .isOne();
    assertThat(count("SELECT count(*) FROM workspace_members WHERE user_id = ?", userId)).isZero();
    assertThat(invitationStatus(invitationId)).isEqualTo("revoked");
    assertThat(
            jdbcTemplate.queryForMap("SELECT assignee_id, status FROM tasks WHERE id = ?", taskId))
        .containsEntry("assignee_id", userId)
        .containsEntry("status", "in_progress");
    assertAccessData(userId, 0);
    assertAccessData(teammate, 1);
  }

  @Test
  @DisplayName("탈퇴하면 담당한 태스크 중 삭제되지 않은 것에만 task.updated를 남기고 태스크는 수정하지 않는다")
  void recordsTaskEventsForDeletedAssignee() throws Exception {
    UUID userId = user();
    UUID teammate = user();
    UUID teamWorkspace = workspace(teammate);
    addMember(teamWorkspace, userId, "member");
    UUID assigned = task(teamWorkspace, userId);
    UUID alsoAssigned = task(teamWorkspace, userId);
    UUID deleted = task(teamWorkspace, userId);
    jdbcTemplate.update("UPDATE tasks SET deleted_at = NOW() WHERE id = ?", deleted);
    UUID teammatesTask = task(teamWorkspace, teammate);
    String rowSql = "SELECT version, updated_at FROM tasks WHERE id = ?";
    var before = jdbcTemplate.queryForMap(rowSql, assigned);

    deleteAccount(userId).andExpect(status().isNoContent());

    assertThat(taskUpdatedEvents(assigned)).isOne();
    assertThat(taskUpdatedEvents(alsoAssigned)).isOne();
    assertThat(taskUpdatedEvents(deleted)).isZero();
    assertThat(taskUpdatedEvents(teammatesTask)).isZero();
    assertThat(
            count(
                "SELECT count(*) FROM outbox_events WHERE workspace_id = ?"
                    + " AND aggregate_type = 'task' AND payload = '{}'::jsonb",
                teamWorkspace))
        .isEqualTo(2);
    assertThat(jdbcTemplate.queryForMap(rowSql, assigned)).isEqualTo(before);
  }

  @Test
  @DisplayName("마이그레이션은 이미 탈퇴한 담당자의 삭제되지 않은 태스크에만 task.updated를 남긴다")
  void migrationRecordsTaskEventsForAlreadyDeletedAssignees() {
    UUID userId = user();
    UUID teammate = user();
    UUID teamWorkspace = workspace(teammate);
    UUID assigned = task(teamWorkspace, userId);
    UUID deleted = task(teamWorkspace, userId);
    jdbcTemplate.update("UPDATE tasks SET deleted_at = NOW() WHERE id = ?", deleted);
    UUID teammatesTask = task(teamWorkspace, teammate);
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(status -> userDeleter.delete(userId));

    new ResourceDatabasePopulator(
            new ClassPathResource(
                "db/migration/V20270101180000__record_task_events_for_deleted_assignees.sql"))
        .execute(jdbcTemplate.getDataSource());

    assertThat(taskUpdatedEvents(assigned)).isOne();
    assertThat(taskUpdatedEvents(deleted)).isZero();
    assertThat(taskUpdatedEvents(teammatesTask)).isZero();
  }

  @Test
  @DisplayName("확인 API는 소유권을 이전해야 하는 워크스페이스와 함께 삭제되는 워크스페이스를 나눠 반환한다")
  void checkSeparatesOwnedWorkspaces() throws Exception {
    UUID userId = user();
    UUID soleWorkspace = workspace(userId);
    UUID sharedWorkspace = workspace(userId);
    addMember(sharedWorkspace, user(), "admin");
    addMember(workspace(user()), userId, "admin");

    mockMvc
        .perform(authorized(get("/api/mobile/me/deletion-check"), userId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ownership_transfer_required.length()").value(1))
        .andExpect(
            jsonPath("$.ownership_transfer_required[0].id").value(sharedWorkspace.toString()))
        .andExpect(jsonPath("$.workspaces_to_delete.length()").value(1))
        .andExpect(jsonPath("$.workspaces_to_delete[0].id").value(soleWorkspace.toString()))
        .andExpect(jsonPath("$.workspaces_to_delete[0].name").value("모먼스"));
  }

  @Test
  @DisplayName("다른 멤버가 있는 워크스페이스의 owner이면 동의했더라도 탈퇴를 거부하고 아무것도 지우지 않는다")
  void rejectsOwnerOfSharedWorkspace() throws Exception {
    UUID userId = user();
    UUID soleWorkspace = workspace(userId);
    UUID sharedWorkspace = workspace(userId);
    addMember(sharedWorkspace, user(), "admin");

    deleteAccount(userId, soleWorkspace, sharedWorkspace)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_OWNERSHIP_TRANSFER_REQUIRED"))
        .andExpect(jsonPath("$.error.details.workspace_ids[0]").value(sharedWorkspace.toString()));

    assertAccountKept(userId, soleWorkspace, sharedWorkspace);
  }

  @Test
  @DisplayName("동의하지 않은 1인 워크스페이스가 있으면 탈퇴를 거부하고 아무것도 지우지 않는다")
  void rejectsUnconfirmedWorkspace() throws Exception {
    UUID userId = user();
    UUID confirmed = workspace(userId);
    UUID unconfirmed = workspace(userId);

    deleteAccount(userId, confirmed)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_DELETION_NOT_CONFIRMED"))
        .andExpect(jsonPath("$.error.details.workspace_ids.length()").value(1))
        .andExpect(jsonPath("$.error.details.workspace_ids[0]").value(unconfirmed.toString()));

    assertAccountKept(userId, confirmed, unconfirmed);
  }

  @Test
  @DisplayName("다른 사람의 워크스페이스를 동의 목록에 넣어도 삭제하지 않는다")
  void ignoresConfirmationOfOthersWorkspace() throws Exception {
    UUID userId = user();
    UUID othersWorkspace = workspace(user());

    deleteAccount(userId, othersWorkspace).andExpect(status().isNoContent());

    assertThat(workspaceExists(othersWorkspace)).isTrue();
  }

  @Test
  @DisplayName("웹에서 탈퇴하면 로그인 쿠키를 지우고, 남은 쿠키로 다시 요청하면 삭제된 계정으로 거부한다")
  void deletesAccountFromWeb() throws Exception {
    UUID userId = user();
    UUID soleWorkspace = workspace(userId);
    accessTokens.issueWebRefreshToken(userId);
    Cookie session = webSession(userId);

    deleteAccountFromWeb(session, userId, soleWorkspace)
        .andExpect(status().isNoContent())
        .andExpect(cookie().maxAge("access_token", 0))
        .andExpect(cookie().path("access_token", "/"))
        .andExpect(cookie().maxAge("refresh_token", 0))
        .andExpect(cookie().path("refresh_token", "/api/auth"));

    assertThat(userService.getProfile(userId).deleted()).isTrue();
    assertThat(workspaceExists(soleWorkspace)).isFalse();
    assertThat(activeRefreshTokens(userId)).isZero();
    deleteAccountFromWeb(session, userId, soleWorkspace)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_ACCOUNT_DELETED"));
  }

  @Test
  @DisplayName("웹에서 요청한 탈퇴가 거부되면 계정과 로그인 쿠키를 그대로 둔다")
  void keepsWebSessionWhenDeletionIsRejected() throws Exception {
    UUID userId = user();
    UUID unconfirmed = workspace(userId);
    accessTokens.issueWebRefreshToken(userId);

    deleteAccountFromWeb(webSession(userId), userId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_DELETION_NOT_CONFIRMED"))
        .andExpect(jsonPath("$.error.details.workspace_ids[0]").value(unconfirmed.toString()))
        .andExpect(header().doesNotExist("Set-Cookie"));

    assertAccountKept(userId, unconfirmed);
    assertThat(activeRefreshTokens(userId)).isOne();
  }

  @Test
  @DisplayName("확인한 계정과 로그인한 계정이 다르면 탈퇴를 거부하고 두 계정을 모두 그대로 둔다")
  void rejectsWebDeletionOfAnotherAccount() throws Exception {
    UUID confirmed = user();
    UUID loggedIn = user();
    accessTokens.issueWebRefreshToken(loggedIn);

    deleteAccountFromWeb(webSession(loggedIn), confirmed)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("USER_DELETION_TARGET_MISMATCH"))
        .andExpect(header().doesNotExist("Set-Cookie"));

    assertAccountKept(confirmed);
    assertAccountKept(loggedIn);
    assertThat(activeRefreshTokens(loggedIn)).isOne();
  }

  @Test
  @DisplayName("웹 확인 API도 소유권을 이전해야 하는 워크스페이스와 함께 삭제되는 워크스페이스를 나눠 반환한다")
  void webCheckSeparatesOwnedWorkspaces() throws Exception {
    UUID userId = user();
    UUID soleWorkspace = workspace(userId);
    UUID sharedWorkspace = workspace(userId);
    addMember(sharedWorkspace, user(), "admin");

    mockMvc
        .perform(
            get("/api/me/deletion-check").cookie(webSession(userId)).header("API-Version", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ownership_transfer_required.length()").value(1))
        .andExpect(
            jsonPath("$.ownership_transfer_required[0].id").value(sharedWorkspace.toString()))
        .andExpect(jsonPath("$.workspaces_to_delete.length()").value(1))
        .andExpect(jsonPath("$.workspaces_to_delete[0].id").value(soleWorkspace.toString()))
        .andExpect(jsonPath("$.workspaces_to_delete[0].name").value("모먼스"));
  }

  @Test
  @DisplayName("로그인하지 않으면 웹의 탈퇴 확인과 탈퇴 요청을 거부한다")
  void rejectsUnauthenticatedWebRequests() throws Exception {
    mockMvc
        .perform(get("/api/me/deletion-check").header("API-Version", "1"))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            post("/api/me/deletion")
                .header("API-Version", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(webDeletionBody(user())))
        .andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("정리 중 하나가 실패하면 앞에서 지운 것까지 모두 되돌린다")
  void rollsBackEverythingWhenAnyStepFails() {
    UUID userId = user();
    UUID soleWorkspace = workspace(userId);
    insertAccessData(userId, soleWorkspace);
    doThrow(new IllegalStateException("cleanup failed")).when(pushUserDataCleaner).cleanUp(any());

    assertThatThrownBy(() -> accountDeletion.delete(userId, Set.of(soleWorkspace)))
        .isInstanceOf(IllegalStateException.class);

    assertAccountKept(userId, soleWorkspace);
    assertAccessData(userId, 1);
  }

  @Test
  @DisplayName("같은 탈퇴 요청이 겹치면 하나만 처리하고 나머지는 거부한다")
  void processesDuplicateRequestOnce() {
    UUID userId = user();
    UUID soleWorkspace = workspace(userId);
    Set<UUID> confirmed = Set.of(soleWorkspace);

    Throwable rejected =
        failureWhile(
            () -> accountDeletion.delete(userId, confirmed),
            () -> accountDeletion.delete(userId, confirmed));

    assertErrorCode(rejected, CommonErrorCode.AUTH_ACCOUNT_DELETED);
    assertThat(
            count(
                "SELECT count(*) FROM outbox_events WHERE workspace_id = ?"
                    + " AND event_type = 'workspace.deleted'",
                soleWorkspace))
        .isOne();
  }

  @Test
  @DisplayName("탈퇴와 겹친 토큰 발급과 갱신은 탈퇴가 커밋된 뒤 거부되고 새 refresh token을 남기지 않는다")
  void rejectsTokenIssuanceDuringDeletion() {
    UUID loggingIn = user();
    UUID refreshing = user();
    String refreshToken = accessTokens.issueMobileRefreshToken(refreshing);

    Throwable rejectedLogin =
        failureWhile(
            () -> accountDeletion.delete(loggingIn, Set.of()),
            () -> accessTokens.issueMobileRefreshToken(loggingIn));
    Throwable rejectedRefresh =
        failureWhile(
            () -> accountDeletion.delete(refreshing, Set.of()),
            () -> mobileAuthService.refresh(refreshToken));

    assertErrorCode(rejectedLogin, CommonErrorCode.AUTH_ACCOUNT_DELETED);
    assertErrorCode(rejectedRefresh, CommonErrorCode.AUTH_ACCOUNT_DELETED);
    assertThat(activeRefreshTokens(loggingIn)).isZero();
    assertThat(activeRefreshTokens(refreshing)).isZero();
  }

  @Test
  @DisplayName("탈퇴가 사용자를 잠근 뒤 토큰을 폐기하기 전에 갱신이 시작돼도 교착 없이 탈퇴하고 갱신은 거부된다")
  void refreshWaitsForDeletionWithoutLockingToken() {
    UUID userId = user();
    String refreshToken = accessTokens.issueMobileRefreshToken(userId);

    Throwable rejected =
        failureOf(
            runWhile(
                () -> userDeleter.lock(userId),
                () -> mobileAuthService.refresh(refreshToken),
                () -> accountDeletion.delete(userId, Set.of())));

    assertErrorCode(rejected, CommonErrorCode.AUTH_ACCOUNT_DELETED);
    assertThat(activeRefreshTokens(userId)).isZero();
  }

  @Test
  @DisplayName("토큰을 갱신하는 중이면 갱신이 커밋된 뒤 탈퇴하면서 새 refresh token까지 폐기한다")
  void revokesTokenRotatedDuringDeletion() throws Exception {
    UUID userId = user();
    String refreshToken = accessTokens.issueMobileRefreshToken(userId);

    runWhile(
            () -> mobileAuthService.refresh(refreshToken),
            () -> accountDeletion.delete(userId, Set.of()))
        .get(10, TimeUnit.SECONDS);

    assertThat(count("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", userId)).isEqualTo(2);
    assertThat(activeRefreshTokens(userId)).isZero();
  }

  @Test
  @DisplayName("인증을 통과한 푸시 등록이 탈퇴와 겹치면 탈퇴가 커밋된 뒤 거부되고 설치를 남기지 않는다")
  void rejectsPushRegistrationDuringDeletion() throws Exception {
    UUID userId = user();
    AtomicReference<ResultActions> registration = new AtomicReference<>();

    runWhile(
            () -> accountDeletion.delete(userId, Set.of()),
            () -> registration.set(registerPush(userId)))
        .get(10, TimeUnit.SECONDS);

    registration
        .get()
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_ACCOUNT_DELETED"));
    assertThat(pushInstallations(userId)).isZero();
  }

  @Test
  @DisplayName("푸시를 등록하는 중이면 등록이 커밋된 뒤 탈퇴하면서 그 설치까지 지운다")
  void deletesPushInstallationRegisteredDuringDeletion() throws Exception {
    UUID userId = user();
    AtomicReference<ResultActions> registration = new AtomicReference<>();

    runWhile(
            () -> registration.set(registerPush(userId)),
            () -> accountDeletion.delete(userId, Set.of()))
        .get(10, TimeUnit.SECONDS);

    registration.get().andExpect(status().isNoContent());
    assertThat(userService.getProfile(userId).deleted()).isTrue();
    assertThat(pushInstallations(userId)).isZero();
  }

  @Test
  @DisplayName("아직 가입하지 않은 워크스페이스에서 받은 초대도 폐기하고 다른 사람의 초대는 그대로 둔다")
  void revokesInvitationsOfUnjoinedWorkspaces() {
    UUID userId = user();
    UUID unjoinedWorkspace = workspace(user());
    UUID invitationId = pendingInvitation(unjoinedWorkspace, userId);
    UUID othersInvitationId = pendingInvitation(unjoinedWorkspace, user());

    accountDeletion.delete(userId, Set.of());

    assertThat(invitationStatus(invitationId)).isEqualTo("revoked");
    assertThat(invitationStatus(othersInvitationId)).isEqualTo("pending");
  }

  @Test
  @DisplayName("관리자가 멤버에서 제거하는 중이면 제거가 커밋된 뒤 탈퇴를 처리한다")
  void deletesAccountAfterConcurrentRemoval() throws Exception {
    UUID owner = user();
    UUID userId = user();
    UUID teamWorkspace = workspace(owner);
    addMember(teamWorkspace, userId, "member");
    pendingInvitation(teamWorkspace, userId);

    runWhile(
            () ->
                workspaceMembershipWriter.remove(
                    new RemoveMembershipCommand(teamWorkspace, owner, userId)),
            () -> accountDeletion.delete(userId, Set.of()))
        .get(10, TimeUnit.SECONDS);

    assertThat(userService.getProfile(userId).deleted()).isTrue();
  }

  @Test
  @DisplayName("1인 워크스페이스에 멤버가 추가되는 중이면 추가가 커밋된 뒤 탈퇴를 거부한다")
  void rejectsWhenMemberJoinsSoleWorkspaceFirst() {
    UUID userId = user();
    UUID joining = user();
    UUID soleWorkspace = workspace(userId);

    Throwable rejected =
        failureWhile(
            () -> join(soleWorkspace, joining),
            () -> accountDeletion.delete(userId, Set.of(soleWorkspace)));

    assertErrorCode(rejected, WorkspaceErrorCode.WORKSPACE_OWNERSHIP_TRANSFER_REQUIRED);
    assertAccountKept(userId, soleWorkspace);
  }

  @Test
  @DisplayName("탈퇴로 삭제되는 워크스페이스에는 멤버를 추가하지 못한다")
  void memberCannotJoinWorkspaceBeingDeleted() {
    UUID userId = user();
    UUID joining = user();
    UUID soleWorkspace = workspace(userId);

    Throwable rejected =
        failureWhile(
            () -> accountDeletion.delete(userId, Set.of(soleWorkspace)),
            () -> join(soleWorkspace, joining));

    assertThat(rejected).isInstanceOf(DataIntegrityViolationException.class);
    assertThat(count("SELECT count(*) FROM workspace_members WHERE user_id = ?", joining)).isZero();
  }

  @Test
  @DisplayName("탈퇴하는 사용자를 멤버로 추가하는 요청은 탈퇴가 커밋된 뒤 거부된다")
  void deletedUserCannotBecomeMember() {
    UUID userId = user();
    UUID teamWorkspace = workspace(user());

    Throwable rejected =
        failureWhile(
            () -> accountDeletion.delete(userId, Set.of()), () -> join(teamWorkspace, userId));

    assertErrorCode(rejected, UserErrorCode.USER_NOT_FOUND);
    assertThat(count("SELECT count(*) FROM workspace_members WHERE user_id = ?", userId)).isZero();
  }

  @Test
  @DisplayName("멤버로 추가되는 중이면 추가가 커밋된 뒤 그 멤버십까지 지우고 탈퇴한다")
  void removesMembershipAddedJustBeforeDeletion() throws Exception {
    UUID userId = user();
    UUID teamWorkspace = workspace(user());

    runWhile(() -> join(teamWorkspace, userId), () -> accountDeletion.delete(userId, Set.of()))
        .get(10, TimeUnit.SECONDS);

    assertThat(userService.getProfile(userId).deleted()).isTrue();
    assertThat(count("SELECT count(*) FROM workspace_members WHERE user_id = ?", userId)).isZero();
  }

  @Test
  @DisplayName("탈퇴하는 중에 초대를 수락하면 초대를 잠그지 않고 기다렸다가 탈퇴가 커밋된 뒤 거부된다")
  void acceptWaitsForDeletionBeforeLockingInvitation() {
    UUID userId = user();
    UUID invitationId = pendingInvitation(workspace(user()), userId);

    Throwable rejected =
        failureWhile(
            () -> accountDeletion.delete(userId, Set.of()),
            () ->
                invitationAcceptor.accept(
                    new AcceptInvitationCommand(userId, invitationToken(invitationId))));

    // 초대를 먼저 잠그면 폐기된 초대를 읽어 INVITATION_REVOKED로 거부됩니다.
    assertErrorCode(rejected, UserErrorCode.USER_NOT_FOUND);
  }

  @Test
  @DisplayName("소유권을 이전받는 중이면 이전이 커밋된 뒤 탈퇴를 거부한다")
  void rejectsWhenOwnershipArrivesFirst() {
    UUID owner = user();
    UUID userId = user();
    UUID teamWorkspace = workspace(owner);
    addMember(teamWorkspace, userId, "admin");

    Throwable rejected =
        failureWhile(
            () ->
                workspaceMembershipWriter.transferOwnership(
                    new TransferOwnershipCommand(teamWorkspace, owner, userId)),
            () -> accountDeletion.delete(userId, Set.of()));

    assertErrorCode(rejected, WorkspaceErrorCode.WORKSPACE_OWNERSHIP_TRANSFER_REQUIRED);
    assertAccountKept(userId, teamWorkspace);
  }

  @Test
  @DisplayName("탈퇴하는 사용자에게 소유권을 이전하면 탈퇴가 커밋된 뒤 거부되고 기존 owner가 남는다")
  void ownershipCannotMoveToDeletedUser() {
    UUID owner = user();
    UUID userId = user();
    UUID teamWorkspace = workspace(owner);
    addMember(teamWorkspace, userId, "admin");

    Throwable rejected =
        failureWhile(
            () -> accountDeletion.delete(userId, Set.of()),
            () ->
                workspaceMembershipWriter.transferOwnership(
                    new TransferOwnershipCommand(teamWorkspace, owner, userId)));

    assertErrorCode(rejected, MembershipErrorCode.WORKSPACE_MEMBER_NOT_FOUND);
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT user_id FROM workspace_members WHERE workspace_id = ? AND role = 'owner'",
                UUID.class,
                teamWorkspace))
        .containsExactly(owner);
  }

  private void assertAccountKept(UUID userId, UUID... ownedWorkspaceIds) {
    UserProfile profile = userService.getProfile(userId);
    assertThat(profile.deleted()).isFalse();
    assertThat(profile.name()).isEqualTo("홍길동");
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT workspace_id FROM workspace_members WHERE user_id = ? AND role = 'owner'",
                UUID.class,
                userId))
        .containsExactlyInAnyOrder(ownedWorkspaceIds);
  }

  /** 로그인 수단, 세션, 푸시, MCP 연결이 각각 {@code expected}건 남아 있는지 확인합니다. */
  private void assertAccessData(UUID userId, int expected) {
    for (String sql :
        new String[] {
          "SELECT count(*) FROM user_identities WHERE user_id = ?",
          "SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL",
          "SELECT count(*) FROM push_installations WHERE user_id = ?",
          "SELECT count(*) FROM push_deliveries WHERE target_user_id = ?",
          "SELECT count(*) FROM mcp_grants WHERE user_id = ? AND revoked_at IS NULL",
          "SELECT count(*) FROM oauth2_authorization WHERE principal_name = ?::text",
          "SELECT count(*) FROM oauth2_authorization_consent WHERE principal_name = ?::text",
          "SELECT count(*) FROM mcp_token_families f JOIN mcp_grants g ON g.id = f.grant_id"
              + " WHERE g.user_id = ?"
        }) {
      assertThat(count(sql, userId)).as(sql).isEqualTo(expected);
    }
  }

  private int activeRefreshTokens(UUID userId) {
    return count(
        "SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL", userId);
  }

  private void insertAccessData(UUID userId, UUID workspaceId) {
    jdbcTemplate.update(
        "INSERT INTO user_identities (id, user_id, provider, provider_user_id)"
            + " VALUES (?, ?, 'google', ?)",
        UUID.randomUUID(),
        userId,
        "sub-" + userId);
    jdbcTemplate.update(
        "INSERT INTO refresh_tokens (id, user_id, token_hash, client_type, expires_at, created_at,"
            + " updated_at) VALUES (?, ?, ?, 'MOBILE', NOW() + INTERVAL '1 day', NOW(), NOW())",
        UUID.randomUUID(),
        userId,
        "hash-" + userId);
    UUID installationId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO push_installations (id, firebase_installation_id, user_id,"
            + " fcm_registration_token, platform, active) VALUES (?, ?, ?, ?, 'android', true)",
        installationId,
        "fid-" + userId,
        userId,
        "fcm-" + userId);
    // 스케줄러가 집어 가지 않도록 완료된 발송으로 저장합니다.
    jdbcTemplate.update(
        "INSERT INTO push_deliveries (outbox_event_id, installation_id, target_user_id, status,"
            + " next_attempt_at) VALUES (1, ?, ?, 'sent', NOW())",
        installationId,
        userId);
    String clientId = "client-" + userId;
    jdbcTemplate.update(
        "INSERT INTO oauth2_registered_client (id, client_id, client_name,"
            + " client_authentication_methods, authorization_grant_types, scopes, client_settings,"
            + " token_settings) VALUES (?, ?, 'client', 'none', 'authorization_code', '', '{}', '{}')",
        clientId,
        clientId);
    jdbcTemplate.update(
        "INSERT INTO oauth2_authorization (id, registered_client_id, principal_name,"
            + " authorization_grant_type) VALUES (?, ?, ?, 'authorization_code')",
        "auth-" + userId,
        clientId,
        userId.toString());
    jdbcTemplate.update(
        "INSERT INTO oauth2_authorization_consent (registered_client_id, principal_name,"
            + " authorities) VALUES (?, ?, 'SCOPE_mcp:tasks:read')",
        clientId,
        userId.toString());
    UUID grantId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO mcp_grants (id, user_id, client_id, workspace_id, scopes, approved_at)"
            + " VALUES (?, ?, ?, ?, ARRAY['mcp:tasks:read'], NOW())",
        grantId,
        userId,
        clientId,
        workspaceId);
    jdbcTemplate.update(
        "INSERT INTO mcp_token_families (id, authorization_id, grant_id) VALUES (?, ?, ?)",
        UUID.randomUUID(),
        "auth-" + userId,
        grantId);
  }

  private void join(UUID workspaceId, UUID userId) {
    workspaceMembershipWriter.addIfAbsent(
        new AddMembershipCommand(workspaceId, userId, WorkspaceRole.MEMBER));
  }

  private Throwable failureWhile(Runnable first, Runnable concurrent) {
    return failureOf(runWhile(first, concurrent));
  }

  private static Throwable failureOf(Future<?> concurrent) {
    try {
      concurrent.get(10, TimeUnit.SECONDS);
    } catch (ExecutionException e) {
      return e.getCause();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    throw new AssertionError("동시 요청이 거부되지 않았습니다");
  }

  /** first를 커밋하기 전에 concurrent를 실행하고, 잠금을 기다리게 한 뒤 커밋해 concurrent의 결과를 반환합니다. */
  private Future<?> runWhile(Runnable first, Runnable concurrent) {
    return runWhile(first, concurrent, () -> {});
  }

  private Future<?> runWhile(Runnable first, Runnable concurrent, Runnable afterWait) {
    try (var executor = Executors.newSingleThreadExecutor()) {
      return new TransactionTemplate(transactionManager)
          .execute(status -> {
            first.run();
            status.flush();
            Future<?> submitted = executor.submit(concurrent);
            awaitLockWaiter();
            afterWait.run();
            return submitted;
          });
    }
  }

  private void awaitLockWaiter() {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (System.nanoTime() < deadline) {
      Integer waiting =
          jdbcTemplate.queryForObject(
              """
              SELECT count(*) FROM pg_locks waiter
              WHERE NOT waiter.granted AND pg_backend_pid() = ANY (pg_blocking_pids(waiter.pid))
              """,
              Integer.class);
      if (waiting != null && waiting > 0) {
        return;
      }
      try {
        Thread.sleep(20);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("잠금 대기 확인 중 중단", e);
      }
    }
    throw new IllegalStateException("동시 요청이 잠금 대기에 들어가지 않았습니다");
  }

  private static void assertErrorCode(Throwable rejected, ErrorCode expected) {
    assertThat(rejected).isInstanceOf(BusinessException.class);
    assertThat(((BusinessException) rejected).getErrorCode()).isEqualTo(expected);
  }

  private ResultActions deleteAccount(UUID userId, UUID... confirmedWorkspaceIds) throws Exception {
    return mockMvc.perform(
        authorized(post("/api/mobile/me/deletion"), userId)
            .contentType(MediaType.APPLICATION_JSON)
            .content(deletionBody(confirmedWorkspaceIds)));
  }

  private ResultActions deleteAccountFromWeb(
      Cookie session, UUID confirmedUserId, UUID... confirmedWorkspaceIds) throws Exception {
    return mockMvc.perform(
        post("/api/me/deletion")
            .cookie(session)
            .header("API-Version", "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(webDeletionBody(confirmedUserId, confirmedWorkspaceIds)));
  }

  private static String webDeletionBody(UUID confirmedUserId, UUID... confirmedWorkspaceIds) {
    return "{\"user_id\":\"%s\",\"confirmed_workspace_ids\":[%s]}"
        .formatted(confirmedUserId, jsonIds(confirmedWorkspaceIds));
  }

  private static String deletionBody(UUID... confirmedWorkspaceIds) {
    return "{\"confirmed_workspace_ids\":[" + jsonIds(confirmedWorkspaceIds) + "]}";
  }

  private static String jsonIds(UUID... ids) {
    return Arrays.stream(ids).map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
  }

  private Cookie webSession(UUID userId) {
    return new Cookie("access_token", accessTokens.issueAccessToken(userId));
  }

  private ResultActions registerPush(UUID userId) {
    try {
      return mockMvc.perform(
          authorized(put("/api/me/push-devices/{firebaseInstallationId}", "fid-" + userId), userId)
              .contentType(MediaType.APPLICATION_JSON)
              .content(
                  "{\"fcm_registration_token\":\"fcm-%s\",\"platform\":\"android\"}"
                      .formatted(userId)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private int pushInstallations(UUID userId) {
    return count("SELECT count(*) FROM push_installations WHERE user_id = ?", userId);
  }

  private MockHttpServletRequestBuilder authorized(
      MockHttpServletRequestBuilder builder, UUID userId) {
    return builder
        .header("Authorization", "Bearer " + accessTokens.issueAccessToken(userId))
        .header("API-Version", "1");
  }

  private UUID user() {
    return userService
        .findOrCreate("account-deletion-" + UUID.randomUUID() + "@momens.works", "홍길동", null)
        .id();
  }

  private UUID workspace(UUID ownerId) {
    UUID workspaceId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, '모먼스', ?)",
        workspaceId,
        "account-deletion-" + workspaceId);
    addMember(workspaceId, ownerId, "owner");
    return workspaceId;
  }

  private void addMember(UUID workspaceId, UUID userId, String role) {
    jdbcTemplate.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, ?)",
        workspaceId,
        userId,
        role);
  }

  private UUID pendingInvitation(UUID workspaceId, UUID inviteeId) {
    UUID invitationId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspace_invitations (id, workspace_id, email, role, token_hash, expires_at)"
            + " VALUES (?, ?, ?, 'member', encode(sha256(convert_to(?, 'UTF8')), 'hex'),"
            + " NOW() + INTERVAL '1 day')",
        invitationId,
        workspaceId,
        userService.getProfile(inviteeId).email(),
        invitationToken(invitationId));
    return invitationId;
  }

  private static String invitationToken(UUID invitationId) {
    return "invitation-" + invitationId;
  }

  private UUID task(UUID workspaceId, UUID assigneeId) {
    UUID projectId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO projects (id, workspace_id, name, owner_id) VALUES (?, ?, '프로젝트', ?)",
        projectId,
        workspaceId,
        assigneeId);
    UUID taskId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO tasks (id, workspace_id, project_id, title, role, status, assignee_id)"
            + " VALUES (?, ?, ?, '태스크', 'backend', 'in_progress', ?)",
        taskId,
        workspaceId,
        projectId,
        assigneeId);
    return taskId;
  }

  private int taskUpdatedEvents(UUID taskId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'task.updated'",
        Integer.class,
        taskId.toString());
  }

  private String invitationStatus(UUID invitationId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM workspace_invitations WHERE id = ?", String.class, invitationId);
  }

  private boolean workspaceExists(UUID workspaceId) {
    return count("SELECT count(*) FROM workspaces WHERE id = ?", workspaceId) == 1;
  }

  private int count(String sql, UUID id) {
    return jdbcTemplate.queryForObject(sql, Integer.class, id);
  }
}
