package works.momens.server.project.core.internal;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.project.core.ProjectDetail;
import works.momens.server.project.core.ProjectDetailReader;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectWriter;
import works.momens.server.project.core.UpdateProjectCommand;

@Service
@RequiredArgsConstructor
class ProjectWriterImpl implements ProjectWriter {

  private final ProjectRepository projectRepository;
  private final ProjectOwnerRepository projectOwnerRepository;
  private final ProjectOwnerMembershipChecker ownerMembershipChecker;
  private final ProjectDetailReader projectDetailReader;
  private final EntityManager entityManager;

  @Override
  @Transactional
  public ProjectDetail update(UpdateProjectCommand command) {
    Project project = lockProject(command.projectId());
    project.update(command);
    projectRepository.flush();
    return detailOf(project);
  }

  @Override
  @Transactional
  public ProjectDetail changeOwners(UUID projectId, List<UUID> ownerUserIds) {
    Project project = lockProject(projectId);
    ownerMembershipChecker.requireWorkspaceMembers(project.getWorkspaceId(), ownerUserIds);

    List<ProjectOwner> current =
        projectOwnerRepository.findByProjectIdInOrderByCreatedAtAscOwnerUserIdAsc(
            List.of(projectId));
    Set<UUID> requestedIds = Set.copyOf(ownerUserIds);
    Set<UUID> addedIds = new HashSet<>(requestedIds);
    current.forEach(owner -> addedIds.remove(owner.getOwnerUserId()));
    List<ProjectOwner> removed =
        current.stream().filter(owner -> !requestedIds.contains(owner.getOwnerUserId())).toList();

    if (!addedIds.isEmpty()
        || !removed.isEmpty()
        || !project.getOwnerId().equals(ownerUserIds.getFirst())) {
      project.changeOwner(ownerUserIds.getFirst());
      projectOwnerRepository.deleteAll(removed);
      projectOwnerRepository.saveAll(
          addedIds.stream().map(ownerId -> ProjectOwner.of(projectId, ownerId)).toList());
      projectRepository.flush();
    }
    return detailOf(project);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void markContextChanged(UUID projectId) {
    projectRepository.touchUpdatedAt(projectId, Instant.now());
  }

  /** 프로젝트에는 version이 없으므로 행을 잠가, 동시에 들어온 변경이 섞이거나 서로의 값을 되돌리지 않게 합니다. */
  private Project lockProject(UUID projectId) {
    Project project =
        projectRepository
            .findActiveForUpdate(projectId)
            .orElseThrow(() ->
                new BusinessException(
                    ProjectErrorCode.PROJECT_NOT_FOUND,
                    Map.of("project_id", projectId.toString())));
    // 호출한 쪽이 같은 트랜잭션에서 먼저 조회했으면 잠금을 얻어도 그때 읽은 값이 남아 있습니다.
    entityManager.refresh(project);
    return project;
  }

  private ProjectDetail detailOf(Project project) {
    return projectDetailReader
        .listByIds(project.getWorkspaceId(), List.of(project.getId()))
        .getFirst();
  }
}
