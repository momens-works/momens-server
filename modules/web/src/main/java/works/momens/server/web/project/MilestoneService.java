package works.momens.server.web.project;

import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.milestone.CreateMilestoneCommand;
import works.momens.server.project.milestone.MilestoneDetail;
import works.momens.server.project.milestone.MilestoneReader;
import works.momens.server.project.milestone.MilestoneWriter;
import works.momens.server.project.milestone.UpdateMilestoneCommand;
import works.momens.server.project.task.TaskWorkflow;
import works.momens.server.web.WorkspaceAccessChecker;
import works.momens.server.web.project.dto.request.CreateMilestoneRequest;
import works.momens.server.web.project.dto.request.UpdateMilestoneOwnersRequest;
import works.momens.server.web.project.dto.request.UpdateWebMilestoneRequest;
import works.momens.server.workspace.membership.WorkspaceRole;

/**
 * 마일스톤 생성과 소유자 변경을 처리하는 조합 서비스입니다. project와 workspace의 public API를 조합하며, 도메인 정책은 직접 소유하지 않습니다.
 *
 * <p>마일스톤만으로는 소속 워크스페이스를 알 수 없으므로 프로젝트를 먼저 조회합니다. 프로젝트가 존재하지 않으면 404를 반환하고, 프로젝트가 존재하면 member 이상의
 * 권한이 있는지 확인합니다. 확인이 끝난 워크스페이스 식별자는 project 모듈에 그대로 전달하여 동일한 조회를 반복하지 않습니다.
 */
@Service
@RequiredArgsConstructor
class MilestoneService {

  private final WorkspaceAccessChecker workspaceAccessChecker;
  private final ProjectReader projectReader;
  private final MilestoneReader milestoneReader;
  private final MilestoneWriter milestoneWriter;
  private final TaskWorkflow workflow;

  @Transactional
  public MilestoneDetail create(UUID projectId, UUID userId, CreateMilestoneRequest request) {
    UUID workspaceId =
        projectReader
            .workspaceIdOf(projectId)
            .orElseThrow(() -> new BusinessException(ProjectErrorCode.PROJECT_NOT_FOUND));
    workspaceAccessChecker.requireRoleAtLeast(workspaceId, userId, WorkspaceRole.MEMBER);
    return milestoneWriter.create(
        new CreateMilestoneCommand(
            projectId,
            workspaceId,
            userId,
            request.name(),
            request.description(),
            request.targetDate(),
            request.healthStatus(),
            request.progress(),
            request.summary(),
            request.lastContextAt(),
            request.ownerUserIds()));
  }

  /** 소속 프로젝트가 삭제됐으면 마일스톤도 없는 것으로 봅니다. */
  @Transactional
  public MilestoneDetail changeOwners(
      UUID milestoneId, UUID userId, UpdateMilestoneOwnersRequest request) {
    UUID projectId = requireProject(milestoneId);
    UUID workspaceId = requireMember(projectId, userId);
    return milestoneWriter.changeOwners(
        milestoneId, workspaceId, request.ownerUserIds(), request.version());
  }

  @Transactional
  public MilestoneDetail update(UUID milestoneId, UUID userId, UpdateWebMilestoneRequest request) {
    requireMember(requireProject(milestoneId), userId);
    if (request.name() != null && request.name().isBlank())
      throw FieldValidationException.forField("name");
    return milestoneWriter.update(
        new UpdateMilestoneCommand(
            milestoneId,
            request.name(),
            null,
            false,
            null,
            request.targetDate(),
            request.targetDateSet(),
            null,
            null,
            null,
            false,
            request.version()));
  }

  @Transactional
  public void delete(UUID milestoneId, UUID userId, Long version) {
    UUID projectId = requireProject(milestoneId);
    requireMember(projectId, userId);
    workflow.detachMilestone(projectId, milestoneId);
    milestoneWriter.delete(milestoneId, version);
  }

  private UUID requireProject(UUID milestoneId) {
    return milestoneReader
        .findProjectId(milestoneId)
        .orElseThrow(() ->
            new BusinessException(
                CommonErrorCode.COMMON_NOT_FOUND, Map.of("milestone_id", milestoneId.toString())));
  }

  private UUID requireMember(UUID projectId, UUID userId) {
    UUID workspaceId =
        projectReader
            .workspaceIdOf(projectId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.COMMON_NOT_FOUND));
    workspaceAccessChecker.requireRoleAtLeast(workspaceId, userId, WorkspaceRole.MEMBER);
    return workspaceId;
  }
}
