package works.momens.server.web.workspace;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.context.ContextLinks;
import works.momens.server.context.EntityRelationReader;
import works.momens.server.context.TaskContextLinks;
import works.momens.server.memory.ConfirmedMemoryDetail;
import works.momens.server.memory.ConfirmedMemoryReader;
import works.momens.server.memory.MemoryCandidateDetail;
import works.momens.server.memory.MemoryCandidateReader;
import works.momens.server.project.blocker.BlockerDetail;
import works.momens.server.project.blocker.BlockerReader;
import works.momens.server.project.core.ProjectDetail;
import works.momens.server.project.core.ProjectDetailReader;
import works.momens.server.project.milestone.MilestoneDetail;
import works.momens.server.project.milestone.MilestoneReader;
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.signal.SignalReader;
import works.momens.server.source.LegacySourceRefDetail;
import works.momens.server.source.SourceRefReader;
import works.momens.server.web.workspace.dto.response.WorkspaceSnapshotResponse;
import works.momens.server.workspace.core.WorkspaceDetail;
import works.momens.server.workspace.core.WorkspaceErrorCode;
import works.momens.server.workspace.core.WorkspaceReader;

@Service
@RequiredArgsConstructor
class WorkspaceSnapshotService {

  private final WorkspaceReader workspaceReader;
  private final WorkspaceMemberListService workspaceMemberListService;
  private final ProjectDetailReader projectDetailReader;
  private final MilestoneReader milestoneReader;
  private final TaskReader taskReader;
  private final BlockerReader blockerReader;
  private final MemoryCandidateReader memoryCandidateReader;
  private final ConfirmedMemoryReader confirmedMemoryReader;
  private final EntityRelationReader entityRelationReader;
  private final SourceRefReader sourceRefReader;
  private final SignalReader signalReader;

  @Transactional(readOnly = true)
  public WorkspaceSnapshotResponse get(UUID workspaceId, UUID userId) {
    WorkspaceDetail workspace =
        workspaceReader
            .findById(workspaceId)
            .orElseThrow(() ->
                new BusinessException(
                    WorkspaceErrorCode.WORKSPACE_NOT_FOUND,
                    Map.of("workspace_id", workspaceId.toString())));
    List<WorkspaceMemberView> members = workspaceMemberListService.list(workspaceId, userId);
    List<ProjectDetail> projects = projectDetailReader.listDetailsByWorkspaceId(workspaceId);
    List<MilestoneDetail> milestones =
        milestoneReader.listDetailsByProjectIds(projects.stream().map(ProjectDetail::id).toList());
    List<TaskSnapshot> tasks = taskReader.listSnapshotsByWorkspaceId(workspaceId);
    List<BlockerDetail> blockers = blockerReader.listDetailsByWorkspaceId(workspaceId);
    List<MemoryCandidateDetail> candidates =
        memoryCandidateReader.listDetailsByWorkspaceId(workspaceId);
    List<ConfirmedMemoryDetail> memories =
        confirmedMemoryReader.listDetailsByWorkspaceId(workspaceId);

    Map<UUID, SignalReader.Snapshot> originSignalsById =
        signalReader
            .findLiveByIds(
                workspaceId,
                tasks.stream().map(TaskSnapshot::originSignalId).filter(Objects::nonNull).toList())
            .stream()
            .collect(Collectors.toMap(SignalReader.Snapshot::id, Function.identity()));

    Map<UUID, TaskContextLinks> linksByTaskId =
        entityRelationReader.findTaskContextLinks(
            workspaceId, tasks.stream().map(TaskSnapshot::id).toList());
    LinkedHashSet<UUID> memoryIds = new LinkedHashSet<>();
    LinkedHashSet<UUID> sourceRefIds = new LinkedHashSet<>();
    linksByTaskId
        .values()
        .forEach(links -> {
          memoryIds.addAll(links.memoryIds());
          sourceRefIds.addAll(links.sourceRefIds());
        });
    Map<UUID, ContextLinks> projectAndMilestoneLinks =
        entityRelationReader.findProjectAndMilestoneContextLinks(
            workspaceId,
            projects.stream().map(ProjectDetail::id).toList(),
            milestones.stream().map(MilestoneDetail::id).toList());
    projectAndMilestoneLinks
        .values()
        .forEach(links -> {
          memoryIds.addAll(links.memoryIds());
          sourceRefIds.addAll(links.sourceRefIds());
        });
    candidates.forEach(candidate -> sourceRefIds.addAll(candidate.sourceRefIds()));
    memories.forEach(memory -> sourceRefIds.addAll(memory.sourceRefIds()));
    List<ConfirmedMemoryDetail> linkedMemories =
        confirmedMemoryReader.findDetailsByIds(workspaceId, memoryIds);
    List<LegacySourceRefDetail> sourceRefs =
        sourceRefReader.findLegacyDetailsByIds(workspaceId, sourceRefIds);

    Map<UUID, List<WorkspaceSnapshotResponse.SnapshotMemoryResponse>> memoriesByTaskId =
        new HashMap<>();
    Map<UUID, List<WorkspaceSnapshotResponse.SnapshotSourceRefResponse>> sourceRefsByTaskId =
        new HashMap<>();
    Map<UUID, Set<UUID>> taskIdsByMemoryId = new HashMap<>();
    Map<UUID, Set<UUID>> taskIdsBySourceRefId = new HashMap<>();
    linksByTaskId.forEach((taskId, links) -> {
      memoriesByTaskId.put(taskId, new ArrayList<>());
      sourceRefsByTaskId.put(taskId, new ArrayList<>());
      links
          .memoryIds()
          .forEach(memoryId ->
              taskIdsByMemoryId
                  .computeIfAbsent(memoryId, ignored -> new LinkedHashSet<>())
                  .add(taskId));
      links
          .sourceRefIds()
          .forEach(sourceRefId ->
              taskIdsBySourceRefId
                  .computeIfAbsent(sourceRefId, ignored -> new LinkedHashSet<>())
                  .add(taskId));
    });
    linkedMemories.forEach(memory -> {
      WorkspaceSnapshotResponse.SnapshotMemoryResponse response =
          WorkspaceSnapshotResponse.SnapshotMemoryResponse.from(memory);
      taskIdsByMemoryId
          .getOrDefault(memory.id(), Set.of())
          .forEach(taskId -> memoriesByTaskId.get(taskId).add(response));
    });
    sourceRefs.forEach(sourceRef -> {
      WorkspaceSnapshotResponse.SnapshotSourceRefResponse response =
          WorkspaceSnapshotResponse.SnapshotSourceRefResponse.from(sourceRef);
      taskIdsBySourceRefId
          .getOrDefault(sourceRef.id(), Set.of())
          .forEach(taskId -> sourceRefsByTaskId.get(taskId).add(response));
    });

    return WorkspaceSnapshotResponse.from(
        workspace,
        members,
        projects,
        milestones,
        tasks,
        originSignalsById,
        blockers,
        candidates,
        memories,
        tasks.stream()
            .filter(task -> linksByTaskId.containsKey(task.id()))
            .map(task -> {
              return new WorkspaceSnapshotResponse.SnapshotTaskContextResponse(
                  task.id(), memoriesByTaskId.get(task.id()), sourceRefsByTaskId.get(task.id()));
            })
            .toList(),
        projectContexts(projects, projectAndMilestoneLinks, linkedMemories),
        milestoneContexts(
            projects, milestones, projectAndMilestoneLinks, linkedMemories, sourceRefs),
        sourceRefs);
  }

  /** 연결 순서를 유지하고, 조회되지 않은 메모리(삭제 등)는 제외합니다. {@code task_contexts}처럼 연결이 있으면 목록이 비어도 항목을 남깁니다. */
  private static List<WorkspaceSnapshotResponse.SnapshotProjectContextResponse> projectContexts(
      List<ProjectDetail> projects,
      Map<UUID, ContextLinks> links,
      List<ConfirmedMemoryDetail> linkedMemories) {
    Map<UUID, WorkspaceSnapshotResponse.SnapshotMemoryResponse> memoriesById =
        memoriesById(linkedMemories);
    List<WorkspaceSnapshotResponse.SnapshotProjectContextResponse> contexts = new ArrayList<>();
    for (ProjectDetail project : projects) {
      ContextLinks link = links.get(project.id());
      if (link == null) {
        continue;
      }
      contexts.add(
          new WorkspaceSnapshotResponse.SnapshotProjectContextResponse(
              project.id(), pick(link.memoryIds(), memoriesById)));
    }
    return contexts;
  }

  /** 관련 프로젝트는 snapshot에 있는(삭제되지 않은) 프로젝트만 남깁니다. */
  private static List<WorkspaceSnapshotResponse.SnapshotMilestoneContextResponse> milestoneContexts(
      List<ProjectDetail> projects,
      List<MilestoneDetail> milestones,
      Map<UUID, ContextLinks> links,
      List<ConfirmedMemoryDetail> linkedMemories,
      List<LegacySourceRefDetail> sourceRefs) {
    Set<UUID> projectIds = new HashSet<>(projects.stream().map(ProjectDetail::id).toList());
    Map<UUID, WorkspaceSnapshotResponse.SnapshotMemoryResponse> memoriesById =
        memoriesById(linkedMemories);
    Map<UUID, WorkspaceSnapshotResponse.SnapshotSourceRefResponse> sourceRefsById = new HashMap<>();
    sourceRefs.forEach(sourceRef ->
        sourceRefsById.put(
            sourceRef.id(), WorkspaceSnapshotResponse.SnapshotSourceRefResponse.from(sourceRef)));
    List<WorkspaceSnapshotResponse.SnapshotMilestoneContextResponse> contexts = new ArrayList<>();
    for (MilestoneDetail milestone : milestones) {
      ContextLinks link = links.get(milestone.id());
      if (link == null) {
        continue;
      }
      contexts.add(
          new WorkspaceSnapshotResponse.SnapshotMilestoneContextResponse(
              milestone.id(),
              link.projectIds().stream().distinct().filter(projectIds::contains).toList(),
              pick(link.memoryIds(), memoriesById),
              pick(link.sourceRefIds(), sourceRefsById)));
    }
    return contexts;
  }

  private static Map<UUID, WorkspaceSnapshotResponse.SnapshotMemoryResponse> memoriesById(
      List<ConfirmedMemoryDetail> memories) {
    Map<UUID, WorkspaceSnapshotResponse.SnapshotMemoryResponse> byId = new HashMap<>();
    memories.forEach(memory ->
        byId.put(memory.id(), WorkspaceSnapshotResponse.SnapshotMemoryResponse.from(memory)));
    return byId;
  }

  /** {@code entity_relations}에는 UNIQUE 제약이 없어 같은 연결이 중복될 수 있으므로 식별자를 한 번씩만 담습니다. */
  private static <T> List<T> pick(List<UUID> ids, Map<UUID, T> byId) {
    return ids.stream().distinct().map(byId::get).filter(Objects::nonNull).toList();
  }
}
