package works.momens.server.workspace.core.internal;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.workspace.core.DeleteWorkspaceCommand;
import works.momens.server.workspace.core.WorkspaceDeleter;
import works.momens.server.workspace.core.WorkspaceDeparture;
import works.momens.server.workspace.core.WorkspaceDeparturePlan;
import works.momens.server.workspace.core.WorkspaceDetail;
import works.momens.server.workspace.core.WorkspaceErrorCode;
import works.momens.server.workspace.core.WorkspaceReader;
import works.momens.server.workspace.membership.LeaveWorkspaceCommand;
import works.momens.server.workspace.membership.UserWorkspaceMembership;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceMembershipWriter;
import works.momens.server.workspace.membership.WorkspaceRole;

@Service
@RequiredArgsConstructor
class WorkspaceDepartureImpl implements WorkspaceDeparture {

  private final WorkspaceRepository workspaceRepository;
  private final WorkspaceReader workspaceReader;
  private final WorkspaceDeleter workspaceDeleter;
  private final WorkspaceMembershipReader workspaceMembershipReader;
  private final WorkspaceMembershipWriter workspaceMembershipWriter;

  @Override
  @Transactional(readOnly = true)
  public WorkspaceDeparturePlan plan(UUID userId) {
    Set<UUID> ownedIds =
        Set.copyOf(ownedWorkspaceIds(workspaceMembershipReader.listUserMemberships(userId)));
    List<WorkspaceDetail> owned =
        workspaceReader.listByMemberUserId(userId).stream()
            .filter(workspace -> ownedIds.contains(workspace.id()))
            .toList();
    return new WorkspaceDeparturePlan(
        owned.stream().filter(workspace -> hasOtherMember(workspace.id())).toList(),
        owned.stream().filter(workspace -> !hasOtherMember(workspace.id())).toList());
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void departAll(UUID userId, Set<UUID> confirmedWorkspaceIds) {
    List<UserWorkspaceMembership> memberships =
        workspaceMembershipWriter.lockUserMemberships(userId);
    List<UUID> ownedIds = ownedWorkspaceIds(memberships);
    if (!ownedIds.isEmpty()) {
      workspaceRepository.lockAll(ownedIds);
    }
    rejectIfAny(
        ownedIds, this::hasOtherMember, WorkspaceErrorCode.WORKSPACE_OWNERSHIP_TRANSFER_REQUIRED);
    rejectIfAny(
        ownedIds,
        workspaceId -> !confirmedWorkspaceIds.contains(workspaceId),
        WorkspaceErrorCode.WORKSPACE_DELETION_NOT_CONFIRMED);

    ownedIds.forEach(
        workspaceId -> workspaceDeleter.delete(new DeleteWorkspaceCommand(workspaceId, userId)));
    memberships.stream()
        .map(UserWorkspaceMembership::workspaceId)
        .filter(workspaceId -> !ownedIds.contains(workspaceId))
        .forEach(workspaceId ->
            workspaceMembershipWriter.leave(new LeaveWorkspaceCommand(workspaceId, userId)));
  }

  private boolean hasOtherMember(UUID workspaceId) {
    return workspaceMembershipReader.listMemberUserIds(workspaceId).size() > 1;
  }

  private static List<UUID> ownedWorkspaceIds(List<UserWorkspaceMembership> memberships) {
    return memberships.stream()
        .filter(membership -> WorkspaceRole.OWNER.value().equals(membership.role()))
        .map(UserWorkspaceMembership::workspaceId)
        .toList();
  }

  private static void rejectIfAny(
      List<UUID> workspaceIds, Predicate<UUID> rejected, WorkspaceErrorCode errorCode) {
    List<String> rejectedIds = workspaceIds.stream().filter(rejected).map(UUID::toString).toList();
    if (!rejectedIds.isEmpty()) {
      throw new BusinessException(errorCode, Map.of("workspace_ids", rejectedIds));
    }
  }
}
