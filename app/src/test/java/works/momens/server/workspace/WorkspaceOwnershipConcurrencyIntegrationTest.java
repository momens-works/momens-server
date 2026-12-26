package works.momens.server.workspace;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.ErrorCode;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.UserService;
import works.momens.server.workspace.core.DeleteWorkspaceCommand;
import works.momens.server.workspace.core.WorkspaceDeleter;
import works.momens.server.workspace.membership.AssignableWorkspaceRole;
import works.momens.server.workspace.membership.ChangeMembershipRoleCommand;
import works.momens.server.workspace.membership.LeaveWorkspaceCommand;
import works.momens.server.workspace.membership.MembershipErrorCode;
import works.momens.server.workspace.membership.RemoveMembershipCommand;
import works.momens.server.workspace.membership.TransferOwnershipCommand;
import works.momens.server.workspace.membership.WorkspaceMembershipWriter;

/** 소유권 이전이 멤버십 변경이나 워크스페이스 삭제와 동시에 진행되더라도 owner가 한 명으로 유지되고, owner만 삭제하는지 검증합니다. */
@SpringBootTest
class WorkspaceOwnershipConcurrencyIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private WorkspaceMembershipWriter workspaceMembershipWriter;
  @Autowired private WorkspaceDeleter workspaceDeleter;
  @Autowired private UserService userService;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private PlatformTransactionManager transactionManager;

  private UUID workspaceId;
  private UUID owner;
  private UUID target;
  private UUID otherAdmin;

  @BeforeEach
  void setUp() {
    workspaceId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, '모먼스', ?)",
        workspaceId,
        "ownership-" + workspaceId);
    owner = member("owner");
    target = member("admin");
    otherAdmin = member("admin");
  }

  @Test
  @DisplayName("같은 owner가 두 명에게 동시에 이전하면 먼저 커밋된 이전만 남는다")
  void secondTransferFromSameOwnerIsForbidden() {
    ErrorCode rejected =
        rejectionWhileTransferring(() ->
            workspaceMembershipWriter.transferOwnership(
                new TransferOwnershipCommand(workspaceId, owner, otherAdmin)));

    assertThat(rejected).isEqualTo(CommonErrorCode.AUTH_FORBIDDEN);
    assertOnlyTargetIsOwner();
    assertThat(readRole(otherAdmin)).isEqualTo("admin");
  }

  @Test
  @DisplayName("이전받는 중인 멤버의 역할 변경은 이전이 커밋되면 거부된다")
  void roleChangeOfNewOwnerIsRejected() {
    ErrorCode rejected =
        rejectionWhileTransferring(() ->
            workspaceMembershipWriter.changeRole(
                new ChangeMembershipRoleCommand(
                    workspaceId, target, AssignableWorkspaceRole.MEMBER)));

    assertThat(rejected).isEqualTo(MembershipErrorCode.WORKSPACE_OWNER_PROTECTED);
    assertOnlyTargetIsOwner();
  }

  @Test
  @DisplayName("이전받는 중인 멤버의 제거는 이전이 커밋되면 거부된다")
  void removalOfNewOwnerIsRejected() {
    ErrorCode rejected =
        rejectionWhileTransferring(() ->
            workspaceMembershipWriter.remove(
                new RemoveMembershipCommand(workspaceId, otherAdmin, target)));

    assertThat(rejected).isEqualTo(MembershipErrorCode.WORKSPACE_OWNER_PROTECTED);
    assertOnlyTargetIsOwner();
  }

  @Test
  @DisplayName("이전받는 중인 멤버가 나가려 하면 이전이 커밋된 뒤 거부된다")
  void leaveOfNewOwnerIsRejected() {
    ErrorCode rejected =
        rejectionWhileTransferring(
            () -> workspaceMembershipWriter.leave(new LeaveWorkspaceCommand(workspaceId, target)));

    assertThat(rejected).isEqualTo(MembershipErrorCode.WORKSPACE_OWNER_CANNOT_LEAVE);
    assertOnlyTargetIsOwner();
  }

  @Test
  @DisplayName("나가는 중인 멤버에게 소유권을 이전하면 나가기가 커밋된 뒤 거부되고 기존 owner가 남는다")
  void transferToLeavingMemberIsRejected() {
    ErrorCode rejected =
        rejectionWhile(
            () -> workspaceMembershipWriter.leave(new LeaveWorkspaceCommand(workspaceId, target)),
            () ->
                workspaceMembershipWriter.transferOwnership(
                    new TransferOwnershipCommand(workspaceId, owner, target)));

    assertThat(rejected).isEqualTo(MembershipErrorCode.WORKSPACE_MEMBER_NOT_FOUND);
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT user_id FROM workspace_members WHERE workspace_id = ? AND role = 'owner'",
                UUID.class,
                workspaceId))
        .containsExactly(owner);
  }

  @Test
  @DisplayName("소유권을 이전하는 중에 기존 owner가 삭제하면 이전이 커밋된 뒤 거부되고 워크스페이스가 남는다")
  void deletionByPreviousOwnerIsForbidden() {
    ErrorCode rejected =
        rejectionWhileTransferring(
            () -> workspaceDeleter.delete(new DeleteWorkspaceCommand(workspaceId, owner)));

    assertThat(rejected).isEqualTo(CommonErrorCode.AUTH_FORBIDDEN);
    assertOnlyTargetIsOwner();
  }

  @Test
  @DisplayName("삭제하는 중에 소유권을 이전하면 삭제가 커밋된 뒤 거부된다")
  void transferDuringDeletionIsForbidden() {
    ErrorCode rejected =
        rejectionWhile(
            () -> workspaceDeleter.delete(new DeleteWorkspaceCommand(workspaceId, owner)),
            () ->
                workspaceMembershipWriter.transferOwnership(
                    new TransferOwnershipCommand(workspaceId, owner, target)));

    assertThat(rejected).isEqualTo(CommonErrorCode.AUTH_FORBIDDEN);
  }

  /** owner에서 target으로의 이전을 커밋하기 전에 concurrent를 실행하고, 잠금을 기다리게 한 뒤 커밋합니다. */
  private ErrorCode rejectionWhileTransferring(Runnable concurrent) {
    return rejectionWhile(
        () ->
            workspaceMembershipWriter.transferOwnership(
                new TransferOwnershipCommand(workspaceId, owner, target)),
        concurrent);
  }

  /** first를 커밋하기 전에 concurrent를 실행하고, 잠금을 기다리게 한 뒤 커밋해 concurrent가 거부된 코드를 반환합니다. */
  private ErrorCode rejectionWhile(Runnable first, Runnable concurrent) {
    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<?> waiting =
          new TransactionTemplate(transactionManager)
              .execute(status -> {
                first.run();
                Future<?> submitted = executor.submit(concurrent);
                awaitLockWaiter();
                return submitted;
              });
      try {
        waiting.get(10, TimeUnit.SECONDS);
        throw new AssertionError("동시 요청이 거부되지 않았습니다");
      } catch (ExecutionException e) {
        assertThat(e.getCause()).isInstanceOf(BusinessException.class);
        return ((BusinessException) e.getCause()).getErrorCode();
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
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

  private void assertOnlyTargetIsOwner() {
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT user_id FROM workspace_members WHERE workspace_id = ? AND role = 'owner'",
                UUID.class,
                workspaceId))
        .containsExactly(target);
    assertThat(readRole(owner)).isEqualTo("admin");
  }

  private UUID member(String role) {
    UUID userId =
        userService
            .findOrCreate("ownership-" + UUID.randomUUID() + "@momens.works", "홍길동", null)
            .id();
    jdbcTemplate.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, ?)",
        workspaceId,
        userId,
        role);
    return userId;
  }

  private String readRole(UUID userId) {
    return jdbcTemplate.queryForObject(
        "SELECT role FROM workspace_members WHERE workspace_id = ? AND user_id = ?",
        String.class,
        workspaceId,
        userId);
  }
}
