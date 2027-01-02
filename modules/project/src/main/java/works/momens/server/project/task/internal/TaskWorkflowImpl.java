package works.momens.server.project.task.internal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.project.task.PatchTaskCommand;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.TaskWorkflow;
import works.momens.server.project.task.TaskWriter;

@Service
@Transactional
@RequiredArgsConstructor
class TaskWorkflowImpl implements TaskWorkflow {
  private final ProjectTaskStateRepository states;
  private final ProjectLabelRepository labels;
  private final TaskRepository tasks;
  private final TaskWriter taskWriter;

  @Override
  @Transactional(readOnly = true)
  public Definition get(UUID projectId) {
    return new Definition(
        states.findByProjectIdOrderByPositionAscIdAsc(projectId).stream()
            .sorted(Comparator.comparing(ProjectTaskState::group))
            .map(ProjectTaskState::view)
            .toList(),
        labels.findByProjectIdOrderByNameAsc(projectId).stream().map(ProjectLabel::view).toList());
  }

  @Override
  public Definition createState(UUID projectId, String name, String color, TaskStatus status) {
    List<ProjectTaskState> existing = lockStates(projectId);
    checkName(existing, null, name);
    states.save(
        new ProjectTaskState(projectId, name, color, status, group(existing, status).size()));
    return get(projectId);
  }

  @Override
  public Definition editState(
      UUID projectId, UUID id, String name, String color, Integer position, boolean makeDefault) {
    List<ProjectTaskState> all = lockStates(projectId);
    ProjectTaskState edited = find(all, id);
    if (name != null) checkName(all, id, name);
    edited.update(name, color);
    if (position != null) {
      List<ProjectTaskState> ordered = group(all, edited.group());
      ordered.remove(edited);
      if (position < 0 || position > ordered.size())
        throw FieldValidationException.forField("position");
      ordered.add(position, edited);
      reorder(ordered);
    }
    if (makeDefault && !edited.isDefaultState()) selectDefault(all, edited);
    return get(projectId);
  }

  @Override
  public Definition deleteState(UUID projectId, UUID id, UUID replacementId) {
    List<ProjectTaskState> all = lockStates(projectId);
    ProjectTaskState target = find(all, id);
    List<ProjectTaskState> remaining = group(all, target.group());
    remaining.remove(target);
    if (remaining.isEmpty() || id.equals(replacementId))
      throw FieldValidationException.forField("state_id");
    ProjectTaskState replacement = replacementId == null ? null : find(all, replacementId);
    List<Task> affected = tasks.findByStateIdAndDeletedAtIsNull(id);
    if (!affected.isEmpty() && replacement == null)
      throw FieldValidationException.forField("replacement_id");
    for (Task task : affected) {
      taskWriter.patch(patchFor(task, false), replacementId, null, null, false);
    }
    if (target.isDefaultState())
      selectDefault(all, replacement == null ? remaining.getFirst() : replacement);
    states.delete(target);
    reorder(remaining);
    return get(projectId);
  }

  @Override
  public Definition saveLabel(UUID projectId, UUID id, String name, String color) {
    states.lockProject(projectId);
    List<ProjectLabel> all = labels.findByProjectIdOrderByNameAsc(projectId);
    if (all.stream()
        .anyMatch(x -> !x.getId().equals(id) && x.getName().equalsIgnoreCase(name.trim())))
      throw FieldValidationException.forField("name");
    ProjectLabel label = id == null ? new ProjectLabel(projectId) : findLabel(all, id);
    label.update(name, color);
    labels.save(label);
    return get(projectId);
  }

  @Override
  public Definition deleteLabel(UUID projectId, UUID id) {
    states.lockProject(projectId);
    ProjectLabel label = findLabel(labels.findByProjectIdOrderByNameAsc(projectId), id);
    for (Task task : tasks.findByProjectIdAndLabelIdsContainingAndDeletedAtIsNull(projectId, id)) {
      taskWriter.patch(
          patchFor(task, false),
          null,
          task.getLabelIds().stream().filter(x -> !x.equals(id)).toList(),
          null,
          false);
    }
    labels.delete(label);
    return get(projectId);
  }

  @Override
  public void detachMilestone(UUID projectId, UUID milestoneId) {
    states.lockProject(projectId);
    for (Task task :
        tasks.findByProjectIdAndMilestoneIdAndDeletedAtIsNull(projectId, milestoneId)) {
      taskWriter.patch(patchFor(task, true));
    }
  }

  private static PatchTaskCommand patchFor(Task task, boolean clearMilestone) {
    return new PatchTaskCommand(
        task.getId(),
        null,
        false,
        null,
        false,
        null,
        false,
        null,
        false,
        null,
        false,
        null,
        clearMilestone,
        null,
        false,
        null,
        false,
        null,
        false,
        task.getVersion());
  }

  private List<ProjectTaskState> lockStates(UUID projectId) {
    states.lockProject(projectId);
    return states.findByProjectIdOrderByPositionAscIdAsc(projectId);
  }

  private void selectDefault(List<ProjectTaskState> all, ProjectTaskState selected) {
    all.forEach(s -> s.changeDefault(false));
    states.flush();
    selected.changeDefault(true);
  }

  private static ProjectTaskState find(List<ProjectTaskState> all, UUID id) {
    return all.stream()
        .filter(s -> s.getId().equals(id))
        .findFirst()
        .orElseThrow(() -> new BusinessException(CommonErrorCode.COMMON_NOT_FOUND));
  }

  private static ProjectLabel findLabel(List<ProjectLabel> all, UUID id) {
    return all.stream()
        .filter(s -> s.getId().equals(id))
        .findFirst()
        .orElseThrow(() -> new BusinessException(CommonErrorCode.COMMON_NOT_FOUND));
  }

  private static void checkName(List<ProjectTaskState> all, UUID id, String name) {
    if (name.isBlank()
        || all.stream()
            .anyMatch(x -> !x.getId().equals(id) && x.getName().equalsIgnoreCase(name.trim())))
      throw FieldValidationException.forField("name");
  }

  private static List<ProjectTaskState> group(List<ProjectTaskState> all, TaskStatus status) {
    return new ArrayList<>(all.stream().filter(x -> x.group() == status).toList());
  }

  private static void reorder(List<ProjectTaskState> ordered) {
    for (int i = 0; i < ordered.size(); i++) ordered.get(i).move(i);
  }
}
