package works.momens.server.workspace.membership.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.workspace.StubUserServiceConfig;
import works.momens.server.workspace.WorkspaceSeedSql;
import works.momens.server.workspace.membership.AddMembershipCommand;
import works.momens.server.workspace.membership.AssignableWorkspaceRole;
import works.momens.server.workspace.membership.ChangeMembershipRoleCommand;
import works.momens.server.workspace.membership.LeaveWorkspaceCommand;
import works.momens.server.workspace.membership.MembershipErrorCode;
import works.momens.server.workspace.membership.PendingInvitationRevoker;
import works.momens.server.workspace.membership.RemoveMembershipCommand;
import works.momens.server.workspace.membership.TransferOwnershipCommand;
import works.momens.server.workspace.membership.WorkspaceMembershipWriter;
import works.momens.server.workspace.membership.WorkspaceRole;

/**
 * 멤버십 변경을 담당하는 public API의 동작을 검증합니다.
 *
 * <p>요청자의 역할에 따른 인가 여부는 이 계층의 책임이 아니므로 검증 범위에서 제외합니다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, WorkspaceMembershipWriterImpl.class, StubUserServiceConfig.class})
class WorkspaceMembershipWriterIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final Instant BACKDATED = Instant.parse("2026-01-01T00:00:00Z");

  @Autowired private WorkspaceMembershipWriter workspaceMembershipWriter;
  @Autowired private WorkspaceMemberRepository workspaceMemberRepository;
  @Autowired private TestEntityManager entityManager;

  @MockitoBean private PendingInvitationRevoker pendingInvitationRevoker;

  @Test
  @DisplayName("변경한 역할이 저장된다")
  void changeRoleUpdatesStoredRole() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-promote");
    UUID member = WorkspaceSeedSql.insertUser(entityManager, "promote@momens.works");
    addMember(workspaceId, member, "member");
    entityManager.flush();
    entityManager.clear();

    workspaceMembershipWriter.changeRole(
        new ChangeMembershipRoleCommand(workspaceId, member, AssignableWorkspaceRole.ADMIN));
    entityManager.flush();
    entityManager.clear();

    assertThat(readRole(workspaceId, member)).isEqualTo("admin");
  }

  @Test
  @DisplayName("역할이 바뀌면 updated_at을 갱신한다")
  void changeRoleRefreshesUpdatedAt() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-role-touched");
    UUID member = WorkspaceSeedSql.insertUser(entityManager, "role-touched@momens.works");
    addMember(workspaceId, member, "member");
    backdateUpdatedAt(workspaceId);

    workspaceMembershipWriter.changeRole(
        new ChangeMembershipRoleCommand(workspaceId, member, AssignableWorkspaceRole.ADMIN));

    assertThat(readUpdatedAt(workspaceId, member)).isAfter(BACKDATED);
  }

  @Test
  @DisplayName("소유권을 이전하면 역할이 바뀐 두 멤버의 updated_at을 갱신한다")
  void transferOwnershipRefreshesUpdatedAtOfBothMembers() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-transfer-touched");
    UUID owner = WorkspaceSeedSql.insertUser(entityManager, "transfer-owner@momens.works");
    UUID admin = WorkspaceSeedSql.insertUser(entityManager, "transfer-admin@momens.works");
    addMember(workspaceId, owner, "owner");
    addMember(workspaceId, admin, "admin");
    backdateUpdatedAt(workspaceId);

    workspaceMembershipWriter.transferOwnership(
        new TransferOwnershipCommand(workspaceId, owner, admin));

    assertThat(readUpdatedAt(workspaceId, owner)).isAfter(BACKDATED);
    assertThat(readUpdatedAt(workspaceId, admin)).isAfter(BACKDATED);
  }

  @Test
  @DisplayName("같은 역할로 변경하면 updated_at을 유지한다")
  void changeRoleToSameRoleKeepsUpdatedAt() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-same-role");
    UUID member = WorkspaceSeedSql.insertUser(entityManager, "same-role@momens.works");
    addMember(workspaceId, member, "admin");
    backdateUpdatedAt(workspaceId);

    workspaceMembershipWriter.changeRole(
        new ChangeMembershipRoleCommand(workspaceId, member, AssignableWorkspaceRole.ADMIN));

    assertThat(readUpdatedAt(workspaceId, member)).isEqualTo(BACKDATED);
  }

  @Test
  @DisplayName("대상이 owner이면 역할을 변경하지 않는다")
  void changeRoleRejectsOwnerTarget() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-owner");
    UUID owner = WorkspaceSeedSql.insertUser(entityManager, "protected@momens.works");
    addMember(workspaceId, owner, "owner");
    entityManager.flush();

    assertThatThrownBy(() ->
            workspaceMembershipWriter.changeRole(
                new ChangeMembershipRoleCommand(
                    workspaceId, owner, AssignableWorkspaceRole.MEMBER)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(MembershipErrorCode.WORKSPACE_OWNER_PROTECTED);
  }

  @Test
  @DisplayName("대상이 멤버가 아니면 역할을 변경하지 않는다")
  void changeRoleRejectsUserWhoIsNotMember() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-absent");
    UUID stranger = WorkspaceSeedSql.insertUser(entityManager, "stranger@momens.works");
    entityManager.flush();

    assertThatThrownBy(() ->
            workspaceMembershipWriter.changeRole(
                new ChangeMembershipRoleCommand(
                    workspaceId, stranger, AssignableWorkspaceRole.ADMIN)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(MembershipErrorCode.WORKSPACE_MEMBER_NOT_FOUND);
  }

  @Test
  @DisplayName("멤버를 제거하면 해당 멤버십은 삭제되고 다른 멤버십은 유지된다")
  void removeDeletesMembership() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-remove");
    UUID admin = WorkspaceSeedSql.insertUser(entityManager, "admin@momens.works");
    UUID member = WorkspaceSeedSql.insertUser(entityManager, "leaving@momens.works");
    addMember(workspaceId, admin, "admin");
    addMember(workspaceId, member, "member");
    entityManager.flush();
    entityManager.clear();

    workspaceMembershipWriter.remove(new RemoveMembershipCommand(workspaceId, admin, member));
    entityManager.flush();
    entityManager.clear();

    assertThat(workspaceMemberRepository.findByWorkspaceIdAndUserId(workspaceId, member)).isEmpty();
    assertThat(workspaceMemberRepository.findByWorkspaceIdAndUserId(workspaceId, admin))
        .isPresent();
  }

  @Test
  @DisplayName("멤버를 제거할 때 멤버십을 삭제하기 전에 대기 중인 초대를 요청자 이름으로 폐기한다")
  void removeRevokesPendingInvitationsBeforeDeletingMembership() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-remove-invites");
    UUID admin = WorkspaceSeedSql.insertUser(entityManager, "remove-invites-admin@momens.works");
    UUID member = WorkspaceSeedSql.insertUser(entityManager, "remove-invites-member@momens.works");
    addMember(workspaceId, member, "member");
    AtomicBoolean memberWhenRevoked = new AtomicBoolean();
    doAnswer(
            invocation -> {
              memberWhenRevoked.set(
                  workspaceMemberRepository
                      .findByWorkspaceIdAndUserId(workspaceId, member)
                      .isPresent());
              return null;
            })
        .when(pendingInvitationRevoker)
        .revokePending(workspaceId, member, admin);

    workspaceMembershipWriter.remove(new RemoveMembershipCommand(workspaceId, admin, member));

    assertThat(memberWhenRevoked).isTrue();
    assertThat(workspaceMemberRepository.findByWorkspaceIdAndUserId(workspaceId, member)).isEmpty();
  }

  @Test
  @DisplayName("자기 제거 요청은 대상 멤버십을 조회하기 전에 거부한다")
  void removeRejectsSelfBeforeLookingUpMembership() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-self");
    UUID stranger = UUID.randomUUID();

    assertThatThrownBy(() ->
            workspaceMembershipWriter.remove(
                new RemoveMembershipCommand(workspaceId, stranger, stranger)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(MembershipErrorCode.WORKSPACE_SELF_REMOVAL_NOT_ALLOWED);
  }

  @Test
  @DisplayName("대상이 owner이면 멤버십을 제거하지 않는다")
  void removeRejectsOwnerTarget() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-keep-owner");
    UUID admin = WorkspaceSeedSql.insertUser(entityManager, "remover@momens.works");
    UUID owner = WorkspaceSeedSql.insertUser(entityManager, "keep@momens.works");
    addMember(workspaceId, admin, "admin");
    addMember(workspaceId, owner, "owner");
    entityManager.flush();

    assertThatThrownBy(() ->
            workspaceMembershipWriter.remove(
                new RemoveMembershipCommand(workspaceId, admin, owner)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(MembershipErrorCode.WORKSPACE_OWNER_PROTECTED);
  }

  @Test
  @DisplayName("대상이 멤버가 아니면 멤버십을 제거하지 않는다")
  void removeRejectsUserWhoIsNotMember() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-gone");
    UUID admin = WorkspaceSeedSql.insertUser(entityManager, "gone-admin@momens.works");
    UUID stranger = WorkspaceSeedSql.insertUser(entityManager, "gone@momens.works");
    addMember(workspaceId, admin, "admin");
    entityManager.flush();

    assertThatThrownBy(() ->
            workspaceMembershipWriter.remove(
                new RemoveMembershipCommand(workspaceId, admin, stranger)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(MembershipErrorCode.WORKSPACE_MEMBER_NOT_FOUND);
  }

  @Test
  @DisplayName("admin과 member가 나가면 자신의 멤버십만 삭제되고 다른 멤버십은 유지된다")
  void leaveDeletesOwnMembershipOnly() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-leave");
    UUID owner = WorkspaceSeedSql.insertUser(entityManager, "leave-owner@momens.works");
    UUID admin = WorkspaceSeedSql.insertUser(entityManager, "leave-admin@momens.works");
    UUID member = WorkspaceSeedSql.insertUser(entityManager, "leave-member@momens.works");
    addMember(workspaceId, owner, "owner");
    addMember(workspaceId, admin, "admin");
    addMember(workspaceId, member, "member");
    entityManager.flush();
    entityManager.clear();

    workspaceMembershipWriter.leave(new LeaveWorkspaceCommand(workspaceId, admin));
    workspaceMembershipWriter.leave(new LeaveWorkspaceCommand(workspaceId, member));
    entityManager.flush();
    entityManager.clear();

    assertThat(workspaceMemberRepository.findByWorkspaceIdAndUserId(workspaceId, admin)).isEmpty();
    assertThat(workspaceMemberRepository.findByWorkspaceIdAndUserId(workspaceId, member)).isEmpty();
    assertThat(readRole(workspaceId, owner)).isEqualTo("owner");
  }

  @Test
  @DisplayName("owner가 나가려 하면 거부하고 멤버십을 유지한다")
  void leaveRejectsOwner() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-leave-owner");
    UUID owner = WorkspaceSeedSql.insertUser(entityManager, "leave-stay@momens.works");
    addMember(workspaceId, owner, "owner");
    entityManager.flush();

    assertThatThrownBy(
            () -> workspaceMembershipWriter.leave(new LeaveWorkspaceCommand(workspaceId, owner)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(MembershipErrorCode.WORKSPACE_OWNER_CANNOT_LEAVE);
    entityManager.clear();
    assertThat(readRole(workspaceId, owner)).isEqualTo("owner");
  }

  @Test
  @DisplayName("멤버가 아닌 사용자가 나가려 하면 거부한다")
  void leaveRejectsUserWhoIsNotMember() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-leave-absent");
    UUID stranger = WorkspaceSeedSql.insertUser(entityManager, "leave-stranger@momens.works");
    entityManager.flush();

    assertThatThrownBy(
            () -> workspaceMembershipWriter.leave(new LeaveWorkspaceCommand(workspaceId, stranger)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(MembershipErrorCode.WORKSPACE_MEMBER_NOT_FOUND);
  }

  @Test
  @DisplayName("이미 멤버인 사용자는 addIfAbsent가 추가하지 않고 기존 역할을 유지한다")
  void addIfAbsentSkipsExistingMember() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-add-existing");
    UUID member = WorkspaceSeedSql.insertUser(entityManager, "existing@momens.works");
    addMember(workspaceId, member, "admin");
    entityManager.flush();
    entityManager.clear();

    assertThat(
            workspaceMembershipWriter.addIfAbsent(
                new AddMembershipCommand(workspaceId, member, WorkspaceRole.MEMBER)))
        .isEmpty();
    entityManager.clear();

    assertThat(readRole(workspaceId, member)).isEqualTo("admin");
  }

  private void addMember(UUID workspaceId, UUID userId, String role) {
    workspaceMemberRepository.save(
        WorkspaceMember.builder().workspaceId(workspaceId).userId(userId).role(role).build());
  }

  /** 저장한 멤버십의 수정 시각을 과거로 옮겨, 변경할 때 갱신됐는지 시계 정밀도와 관계없이 확인할 수 있게 합니다. */
  private void backdateUpdatedAt(UUID workspaceId) {
    entityManager.flush();
    entityManager
        .getEntityManager()
        .createNativeQuery("UPDATE workspace_members SET updated_at = ?1 WHERE workspace_id = ?2")
        .setParameter(1, BACKDATED)
        .setParameter(2, workspaceId)
        .executeUpdate();
    entityManager.clear();
  }

  private Instant readUpdatedAt(UUID workspaceId, UUID userId) {
    return workspaceMemberRepository
        .findByWorkspaceIdAndUserId(workspaceId, userId)
        .orElseThrow()
        .getUpdatedAt();
  }

  private String readRole(UUID workspaceId, UUID userId) {
    return workspaceMemberRepository
        .findByWorkspaceIdAndUserId(workspaceId, userId)
        .orElseThrow()
        .getRole();
  }
}
