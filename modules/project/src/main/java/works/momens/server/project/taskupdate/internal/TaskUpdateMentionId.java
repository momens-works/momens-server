package works.momens.server.project.taskupdate.internal;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

public class TaskUpdateMentionId implements Serializable {

  private UUID taskUpdateId;
  private UUID mentionedUserId;

  public TaskUpdateMentionId() {}

  TaskUpdateMentionId(UUID taskUpdateId, UUID mentionedUserId) {
    this.taskUpdateId = taskUpdateId;
    this.mentionedUserId = mentionedUserId;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (!(o instanceof TaskUpdateMentionId that)) {
      return false;
    }
    return Objects.equals(taskUpdateId, that.taskUpdateId)
        && Objects.equals(mentionedUserId, that.mentionedUserId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(taskUpdateId, mentionedUserId);
  }
}
