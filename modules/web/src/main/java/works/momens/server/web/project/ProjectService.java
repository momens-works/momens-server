package works.momens.server.web.project;

import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.project.core.CreateProjectCommand;
import works.momens.server.project.core.ProjectCreator;
import works.momens.server.project.core.ProjectDetail;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.core.ProjectWriter;
import works.momens.server.web.WorkspaceAccessChecker;
import works.momens.server.web.project.dto.request.CreateProjectRequest;
import works.momens.server.web.project.dto.request.UpdateProjectOwnersRequest;
import works.momens.server.workspace.membership.WorkspaceRole;

/**
 * 프로젝트 생성과 소유자 변경을 처리하는 조합 서비스입니다. workspace와 project의 public API를 조합하며, 도메인 정책은 직접 소유하지 않습니다.
 *
 * <p>이 서비스에서는 요청자의 권한만 확인합니다. 프로젝트를 생성하거나 소유자를 변경하려면 admin 이상의 권한이 필요합니다. 생성할 때는 워크스페이스, 소유자를 변경할
 * 때는 프로젝트의 존재 여부를 요청자의 역할보다 먼저 확인합니다. 확인 순서를 바꾸면 존재하지 않는 대상에 대해 404가 아닌 403을 반환하게 됩니다.
 *
 * <p>저장할 값의 유효성은 project 모듈에서 검증합니다.
 */
@Service
@RequiredArgsConstructor
class ProjectService {

  private final WorkspaceAccessChecker workspaceAccessChecker;
  private final ProjectCreator projectCreator;
  private final ProjectReader projectReader;
  private final ProjectWriter projectWriter;

  @Transactional
  public ProjectDetail create(UUID workspaceId, UUID userId, CreateProjectRequest request) {
    workspaceAccessChecker.requireWorkspaceExists(workspaceId);
    workspaceAccessChecker.requireRoleAtLeast(workspaceId, userId, WorkspaceRole.ADMIN);
    return projectCreator.create(
        new CreateProjectCommand(
            workspaceId,
            userId,
            request.name(),
            request.description(),
            request.targetDate(),
            request.healthStatus(),
            request.progress(),
            request.summary(),
            request.unresolvedCount(),
            request.vocSignalCount(),
            request.lastContextAt(),
            request.ownerUserIds(),
            null));
  }

  @Transactional
  public ProjectDetail changeOwners(
      UUID projectId, UUID userId, UpdateProjectOwnersRequest request) {
    UUID workspaceId =
        projectReader
            .workspaceIdOf(projectId)
            .orElseThrow(() ->
                new BusinessException(
                    ProjectErrorCode.PROJECT_NOT_FOUND,
                    Map.of("project_id", projectId.toString())));
    workspaceAccessChecker.requireRoleAtLeast(workspaceId, userId, WorkspaceRole.ADMIN);
    return projectWriter.changeOwners(projectId, request.ownerUserIds());
  }
}
