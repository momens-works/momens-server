package works.momens.server.web.project;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.task.TaskWorkflow;
import works.momens.server.web.WorkspaceAccessChecker;
import works.momens.server.web.project.dto.request.CreateProjectStateRequest;
import works.momens.server.web.project.dto.request.EditProjectStateRequest;
import works.momens.server.web.project.dto.request.SaveProjectLabelRequest;
import works.momens.server.web.project.dto.response.WebWorkflowResponse;
import works.momens.server.workspace.membership.WorkspaceRole;

@Service
@RequiredArgsConstructor
class WorkflowService {
  private final ProjectReader projects;
  private final TaskWorkflow workflow;
  private final WorkspaceAccessChecker access;

  private void authorize(UUID projectId, UUID userId, WorkspaceRole role) {
    UUID workspaceId =
        projects
            .workspaceIdOf(projectId)
            .orElseThrow(() -> new BusinessException(ProjectErrorCode.PROJECT_NOT_FOUND));
    access.requireRoleAtLeast(workspaceId, userId, role);
  }

  @Transactional(readOnly = true)
  public WebWorkflowResponse getProjectWorkflow(UUID projectId, UUID userId) {
    authorize(projectId, userId, WorkspaceRole.MEMBER);
    return WebWorkflowResponse.from(workflow.get(projectId));
  }

  @Transactional
  public WebWorkflowResponse createProjectState(
      UUID projectId, CreateProjectStateRequest request, UUID userId) {
    authorize(projectId, userId, WorkspaceRole.ADMIN);
    return WebWorkflowResponse.from(
        workflow.createState(projectId, request.name(), request.color(), request.status()));
  }

  @Transactional
  public WebWorkflowResponse editProjectState(
      UUID projectId, UUID id, EditProjectStateRequest request, UUID userId) {
    authorize(projectId, userId, WorkspaceRole.ADMIN);
    return WebWorkflowResponse.from(
        workflow.editState(
            projectId,
            id,
            request.name(),
            request.color(),
            request.position(),
            Boolean.TRUE.equals(request.isDefault())));
  }

  @Transactional
  public WebWorkflowResponse deleteProjectState(
      UUID projectId, UUID id, UUID replacementId, UUID userId) {
    authorize(projectId, userId, WorkspaceRole.ADMIN);
    return WebWorkflowResponse.from(workflow.deleteState(projectId, id, replacementId));
  }

  @Transactional
  public WebWorkflowResponse createProjectLabel(
      UUID projectId, SaveProjectLabelRequest request, UUID userId) {
    authorize(projectId, userId, WorkspaceRole.ADMIN);
    return WebWorkflowResponse.from(
        workflow.saveLabel(projectId, null, request.name(), request.color()));
  }

  @Transactional
  public WebWorkflowResponse editProjectLabel(
      UUID projectId, UUID id, SaveProjectLabelRequest request, UUID userId) {
    authorize(projectId, userId, WorkspaceRole.ADMIN);
    return WebWorkflowResponse.from(
        workflow.saveLabel(projectId, id, request.name(), request.color()));
  }

  @Transactional
  public WebWorkflowResponse deleteProjectLabel(UUID projectId, UUID id, UUID userId) {
    authorize(projectId, userId, WorkspaceRole.ADMIN);
    return WebWorkflowResponse.from(workflow.deleteLabel(projectId, id));
  }
}
