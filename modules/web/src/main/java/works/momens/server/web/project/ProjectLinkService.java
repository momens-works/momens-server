package works.momens.server.web.project;

import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.context.ContextErrorCode;
import works.momens.server.context.EntityRelationCommand;
import works.momens.server.context.EntityRelationWriter;
import works.momens.server.context.EntityType;
import works.momens.server.context.RelationType;
import works.momens.server.memory.ConfirmedMemoryReader;
import works.momens.server.memory.MemoryErrorCode;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.core.ProjectWriter;
import works.momens.server.project.milestone.MilestoneReader;
import works.momens.server.project.milestone.MilestoneWriter;
import works.momens.server.source.SourceRefWriter;
import works.momens.server.web.WorkspaceAccessChecker;
import works.momens.server.workspace.membership.WorkspaceRole;

/**
 * 프로젝트와 마일스톤에 메모리, 관련 프로젝트, source-ref를 연결하고 해제하는 조합 서비스입니다. 태스크의 {@code TaskLinkService}와 같은 방식으로
 * 연결을 {@code context} 모듈에 저장하고, 연결이 바뀌면 대상의 수정 시각을 갱신합니다.
 *
 * <p>연결할 메모리나 관련 프로젝트를 조회하기 전에 멤버십을 확인해, 멤버가 아닌 사용자에게 그 대상의 존재 여부를 알려 주지 않습니다. 연결의 출발점인 프로젝트·마일스톤의
 * 존재 여부는 다른 웹 API처럼 404와 403의 차이로 드러납니다.
 */
@Service
@RequiredArgsConstructor
class ProjectLinkService {

  private final ProjectReader projectReader;
  private final ProjectWriter projectWriter;
  private final MilestoneReader milestoneReader;
  private final MilestoneWriter milestoneWriter;
  private final ConfirmedMemoryReader confirmedMemoryReader;
  private final SourceRefWriter sourceRefWriter;
  private final EntityRelationWriter entityRelationWriter;
  private final WorkspaceAccessChecker workspaceAccessChecker;

  @Transactional
  public void linkProjectMemory(UUID projectId, UUID memoryId, UUID userId) {
    UUID workspaceId = requireProjectMember(projectId, userId);
    requireSameWorkspace(workspaceId, memoryWorkspaceId(memoryId));
    entityRelationWriter.link(
        command(workspaceId, EntityType.PROJECT, projectId, EntityType.MEMORY, memoryId));
    projectWriter.markContextChanged(projectId);
  }

  @Transactional
  public void unlinkProjectMemory(UUID projectId, UUID memoryId, UUID userId) {
    UUID workspaceId = requireProjectMember(projectId, userId);
    requireUnlinked(
        entityRelationWriter.unlink(
            command(workspaceId, EntityType.PROJECT, projectId, EntityType.MEMORY, memoryId)));
    projectWriter.markContextChanged(projectId);
  }

  @Transactional
  public void linkMilestoneMemory(UUID milestoneId, UUID memoryId, UUID userId) {
    UUID workspaceId = requireMilestoneMember(milestoneId, userId);
    requireSameWorkspace(workspaceId, memoryWorkspaceId(memoryId));
    linkToMilestone(workspaceId, milestoneId, EntityType.MEMORY, memoryId);
  }

  @Transactional
  public void unlinkMilestoneMemory(UUID milestoneId, UUID memoryId, UUID userId) {
    UUID workspaceId = requireMilestoneMember(milestoneId, userId);
    unlinkFromMilestone(workspaceId, milestoneId, EntityType.MEMORY, memoryId);
  }

  @Transactional
  public void linkMilestoneProject(UUID milestoneId, UUID projectId, UUID userId) {
    UUID workspaceId = requireMilestoneMember(milestoneId, userId);
    requireSameWorkspace(workspaceId, projectWorkspaceId(projectId));
    linkToMilestone(workspaceId, milestoneId, EntityType.PROJECT, projectId);
  }

  @Transactional
  public void unlinkMilestoneProject(UUID milestoneId, UUID projectId, UUID userId) {
    UUID workspaceId = requireMilestoneMember(milestoneId, userId);
    unlinkFromMilestone(workspaceId, milestoneId, EntityType.PROJECT, projectId);
  }

  @Transactional
  public UUID createMilestoneSourceRef(
      UUID milestoneId, UUID userId, String sourceUrl, String sourceType, String title) {
    UUID workspaceId = requireMilestoneMember(milestoneId, userId);
    UUID sourceRefId =
        sourceRefWriter.createManualLink(
            new SourceRefWriter.NewManualLink(workspaceId, sourceType, sourceUrl, title));
    linkToMilestone(workspaceId, milestoneId, EntityType.SOURCE_OBJECT, sourceRefId);
    return sourceRefId;
  }

  @Transactional
  public void unlinkMilestoneSourceRef(UUID milestoneId, UUID sourceRefId, UUID userId) {
    UUID workspaceId = requireMilestoneMember(milestoneId, userId);
    unlinkFromMilestone(workspaceId, milestoneId, EntityType.SOURCE_OBJECT, sourceRefId);
  }

  private void linkToMilestone(
      UUID workspaceId, UUID milestoneId, EntityType toEntityType, UUID toEntityId) {
    entityRelationWriter.link(
        command(workspaceId, EntityType.MILESTONE, milestoneId, toEntityType, toEntityId));
    milestoneWriter.markContextChanged(milestoneId);
  }

  private void unlinkFromMilestone(
      UUID workspaceId, UUID milestoneId, EntityType toEntityType, UUID toEntityId) {
    requireUnlinked(
        entityRelationWriter.unlink(
            command(workspaceId, EntityType.MILESTONE, milestoneId, toEntityType, toEntityId)));
    milestoneWriter.markContextChanged(milestoneId);
  }

  private UUID requireProjectMember(UUID projectId, UUID userId) {
    UUID workspaceId = projectWorkspaceId(projectId);
    workspaceAccessChecker.requireRoleAtLeast(workspaceId, userId, WorkspaceRole.MEMBER);
    return workspaceId;
  }

  /** 마일스톤에는 워크스페이스가 없으므로 소속 프로젝트로 찾습니다. 소속 프로젝트가 삭제됐으면 마일스톤도 없는 것으로 봅니다. */
  private UUID requireMilestoneMember(UUID milestoneId, UUID userId) {
    UUID workspaceId =
        milestoneReader
            .findProjectId(milestoneId)
            .flatMap(projectReader::workspaceIdOf)
            .orElseThrow(() ->
                new BusinessException(
                    CommonErrorCode.COMMON_NOT_FOUND,
                    Map.of("milestone_id", milestoneId.toString())));
    workspaceAccessChecker.requireRoleAtLeast(workspaceId, userId, WorkspaceRole.MEMBER);
    return workspaceId;
  }

  private UUID projectWorkspaceId(UUID projectId) {
    return projectReader
        .workspaceIdOf(projectId)
        .orElseThrow(() ->
            new BusinessException(
                ProjectErrorCode.PROJECT_NOT_FOUND, Map.of("project_id", projectId.toString())));
  }

  private UUID memoryWorkspaceId(UUID memoryId) {
    return confirmedMemoryReader
        .findWorkspaceId(memoryId)
        .orElseThrow(() ->
            new BusinessException(
                MemoryErrorCode.MEMORY_NOT_FOUND, Map.of("memory_id", memoryId.toString())));
  }

  private void requireSameWorkspace(UUID workspaceId, UUID targetWorkspaceId) {
    if (!workspaceId.equals(targetWorkspaceId)) {
      throw new BusinessException(ContextErrorCode.CONTEXT_CROSS_WORKSPACE_LINK_NOT_ALLOWED);
    }
  }

  private void requireUnlinked(boolean unlinked) {
    if (!unlinked) {
      throw new BusinessException(ContextErrorCode.CONTEXT_LINK_NOT_FOUND);
    }
  }

  private static EntityRelationCommand command(
      UUID workspaceId,
      EntityType fromEntityType,
      UUID fromEntityId,
      EntityType toEntityType,
      UUID toEntityId) {
    return new EntityRelationCommand(
        workspaceId,
        fromEntityType,
        fromEntityId,
        RelationType.LINKED_TO,
        toEntityType,
        toEntityId);
  }
}
