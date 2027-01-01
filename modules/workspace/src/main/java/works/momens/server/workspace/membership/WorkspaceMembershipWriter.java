package works.momens.server.workspace.membership;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * workspace 멤버십 변경 public API.
 *
 * <p>멤버십을 변경할 수 있는지에 관한 도메인 규칙은 이 모듈이 소유합니다. 요청자의 역할이 충분한지는 호출하는 쪽에서 먼저 확인합니다.
 */
public interface WorkspaceMembershipWriter {

  /**
   * 사용자가 아직 워크스페이스 멤버가 아닌 경우에만 멤버십을 추가하고 새로 생성한 멤버십을 반환합니다.
   *
   * <p>이미 멤버인 경우에는 빈 값을 반환합니다. 초대 수락 흐름에서는 이 반환값으로 기존 멤버 여부를 판정하며, 워크스페이스 생성 시 owner 멤버십을 추가하는
   * 경로에서도 같은 메서드를 사용합니다. 탈퇴한 사용자이면 {@code USER_NOT_FOUND}를 던집니다.
   */
  Optional<WorkspaceMembershipDetail> addIfAbsent(AddMembershipCommand command);

  /**
   * 이메일로 사용자를 조회해 초대 없이 워크스페이스 멤버로 바로 추가합니다.
   *
   * <p>사용자가 이미 같은 역할로 참여하고 있으면 아무 값도 변경하지 않고 성공으로 처리합니다. 다른 역할로 참여하고 있으면 기존 역할을 덮어쓰지 않고 {@code
   * WORKSPACE_MEMBER_ROLE_CONFLICT}를 던집니다. 이메일에 해당하는 사용자가 없으면 {@code WORKSPACE_INVITEE_NOT_FOUND},
   * 조회한 뒤 사용자가 탈퇴했으면 {@code USER_NOT_FOUND}를 던집니다.
   */
  void addByEmail(AddMembershipByEmailCommand command);

  /**
   * 멤버의 역할을 변경합니다.
   *
   * <p>대상이 멤버가 아니면 {@code WORKSPACE_MEMBER_NOT_FOUND}, 대상이 owner이면 {@code
   * WORKSPACE_OWNER_PROTECTED}를 던집니다. 요청자가 owner이더라도 다른 owner의 역할은 변경할 수 없습니다.
   */
  void changeRole(ChangeMembershipRoleCommand command);

  /**
   * 소유권을 admin 멤버에게 이전하고 기존 owner의 역할을 admin으로 변경합니다.
   *
   * <p>{@code ownerUserId}가 owner가 아니면 {@code AUTH_FORBIDDEN}, 대상이 멤버가 아니면 {@code
   * WORKSPACE_MEMBER_NOT_FOUND}, 대상이 admin이 아니거나 {@code ownerUserId} 자신이면 {@code
   * WORKSPACE_OWNERSHIP_TARGET_NOT_ADMIN}을 던집니다.
   *
   * <p>호출하는 쪽에서 owner인지 확인한 뒤에도 다른 이전이 먼저 커밋될 수 있어 변경할 때 다시 확인합니다. 같은 owner의 이전 요청이 동시에 들어오면 하나만
   * 성공합니다.
   */
  void transferOwnership(TransferOwnershipCommand command);

  /**
   * 소유권이 바뀌지 않도록 owner의 멤버십을 호출자 트랜잭션이 끝날 때까지 잠급니다.
   *
   * <p>{@code ownerUserId}가 owner가 아니면 {@code AUTH_FORBIDDEN}을 던집니다.
   */
  void lockOwner(UUID workspaceId, UUID ownerUserId);

  /** 역할이 바뀌지 않도록 사용자의 모든 멤버십을 호출자 트랜잭션이 끝날 때까지 잠그고 반환합니다. */
  List<UserWorkspaceMembership> lockUserMemberships(UUID userId);

  /**
   * 멤버를 워크스페이스에서 제거합니다.
   *
   * <p>요청자와 대상이 같으면 {@code WORKSPACE_SELF_REMOVAL_NOT_ALLOWED}를 던집니다. 대상이 멤버인지 확인하기 전에 판정하므로, 존재하지
   * 않는 사용자 ID에 요청자 자신의 ID를 전달해도 자기 제거 요청으로 판정합니다.
   *
   * <p>대상의 이메일로 보낸 대기 중인 초대도 같은 트랜잭션에서 폐기합니다.
   */
  void remove(RemoveMembershipCommand command);

  /**
   * 요청자가 워크스페이스에서 나갑니다.
   *
   * <p>요청자가 owner이면 {@code WORKSPACE_OWNER_CANNOT_LEAVE}, 멤버가 아니면 {@code
   * WORKSPACE_MEMBER_NOT_FOUND}를 던집니다. owner 여부를 삭제할 때 확인하므로, 요청자에게 소유권을 이전하는 요청이 먼저 커밋되면 나가기를
   * 거부합니다.
   *
   * <p>요청자의 이메일로 보낸 대기 중인 초대도 같은 트랜잭션에서 폐기합니다.
   */
  void leave(LeaveWorkspaceCommand command);
}
