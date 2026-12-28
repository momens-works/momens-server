package works.momens.server.web.user.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import works.momens.server.workspace.core.WorkspaceDeparturePlan;
import works.momens.server.workspace.core.WorkspaceDetail;

@Schema(name = "AccountDeletionCheck", description = "회원 탈퇴 전에 확인할 워크스페이스")
public record AccountDeletionCheckResponse(
    @Schema(description = "다른 멤버가 있어 소유권을 먼저 이전해야 하는 워크스페이스. 비어 있어야 탈퇴할 수 있음")
        List<WorkspaceResponse> ownershipTransferRequired,
    @Schema(description = "혼자 쓰고 있어 탈퇴하면 함께 삭제되는 워크스페이스")
        List<WorkspaceResponse> workspacesToDelete) {

  @Schema(name = "AccountDeletionWorkspace", description = "워크스페이스")
  public record WorkspaceResponse(
      @Schema(description = "워크스페이스 식별자", example = "5d2f7f3a-5db1-4f2c-8b9e-13607dd1f5e8") UUID id,
      @Schema(description = "이름", example = "모먼스") String name) {}

  public static AccountDeletionCheckResponse from(WorkspaceDeparturePlan plan) {
    return new AccountDeletionCheckResponse(
        toResponses(plan.ownershipTransferRequired()), toResponses(plan.toDelete()));
  }

  private static List<WorkspaceResponse> toResponses(List<WorkspaceDetail> workspaces) {
    return workspaces.stream()
        .map(workspace -> new WorkspaceResponse(workspace.id(), workspace.name()))
        .toList();
  }
}
