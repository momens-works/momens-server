package works.momens.server.project.task.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import works.momens.server.common.persistence.BaseEntity;
import works.momens.server.project.task.TaskStatus;
import works.momens.server.project.task.TaskWorkflow;

@Getter
@Entity
@Table(name = "project_task_states")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class ProjectTaskState extends BaseEntity {
  @Column(nullable = false)
  private UUID projectId;

  @Column(nullable = false)
  private String name;

  @Column(nullable = false)
  private String color;

  @Column(nullable = false)
  private String status;

  @Column(nullable = false)
  private int position;

  @Column(name = "is_default", nullable = false)
  private boolean defaultState;

  ProjectTaskState(UUID projectId, String name, String color, TaskStatus status, int position) {
    this.projectId = projectId;
    this.status = status.value();
    update(name, color);
    move(position);
  }

  void update(String name, String color) {
    if (name != null) this.name = name.trim();
    if (color != null) this.color = color;
  }

  void move(int index) {
    position = index;
  }

  void changeDefault(boolean selected) {
    defaultState = selected;
  }

  TaskStatus group() {
    return TaskStatus.from(status).orElseThrow();
  }

  TaskWorkflow.State view() {
    return new TaskWorkflow.State(getId(), name, color, group(), position, defaultState);
  }
}
