package works.momens.server.project.task;

import java.util.List;
import java.util.UUID;

public interface TaskWorkflow {
  record State(
      UUID id, String name, String color, TaskStatus status, int position, boolean isDefault) {}

  record Label(UUID id, String name, String color) {}

  record Definition(List<State> states, List<Label> labels) {}

  void detachMilestone(UUID projectId, UUID milestoneId);

  Definition get(UUID projectId);

  Definition createState(UUID projectId, String name, String color, TaskStatus status);

  Definition editState(
      UUID projectId, UUID id, String name, String color, Integer position, boolean makeDefault);

  Definition deleteState(UUID projectId, UUID id, UUID replacementId);

  Definition saveLabel(UUID projectId, UUID id, String name, String color);

  Definition deleteLabel(UUID projectId, UUID id);
}
