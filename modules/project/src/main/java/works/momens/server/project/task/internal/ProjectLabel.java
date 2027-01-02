package works.momens.server.project.task.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import works.momens.server.common.persistence.BaseEntity;
import works.momens.server.project.task.TaskWorkflow;

@Getter
@Entity
@Table(name = "project_labels")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class ProjectLabel extends BaseEntity {
  @Column(nullable = false)
  private UUID projectId;

  @Column(nullable = false)
  private String name;

  @Column(nullable = false)
  private String color;

  ProjectLabel(UUID projectId) {
    this.projectId = projectId;
  }

  void update(String name, String color) {
    this.name = name.trim();
    this.color = color;
  }

  TaskWorkflow.Label view() {
    return new TaskWorkflow.Label(getId(), name, color);
  }
}
