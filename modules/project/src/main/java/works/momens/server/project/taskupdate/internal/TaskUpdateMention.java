package works.momens.server.project.taskupdate.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

/**
 * 댓글이 멘션한 사용자와의 관계입니다. 댓글은 수정 경로가 없어 행은 댓글 생성과 함께 추가만 되므로, {@code save()}가 merge 조회 없이 바로 insert하도록
 * {@link Persistable}을 구현합니다.
 */
@Getter
@Entity
@Table(name = "task_update_mentions")
@IdClass(TaskUpdateMentionId.class)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class TaskUpdateMention implements Persistable<TaskUpdateMentionId> {

  @Id
  @Column(name = "task_update_id", columnDefinition = "uuid")
  private UUID taskUpdateId;

  @Id
  @Column(name = "mentioned_user_id", columnDefinition = "uuid")
  private UUID mentionedUserId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Transient private boolean isNew = true;

  static TaskUpdateMention of(TaskUpdate update, UUID mentionedUserId) {
    TaskUpdateMention mention = new TaskUpdateMention();
    mention.taskUpdateId = update.getId();
    mention.mentionedUserId = mentionedUserId;
    mention.createdAt = update.getCreatedAt();
    return mention;
  }

  @Override
  public TaskUpdateMentionId getId() {
    return new TaskUpdateMentionId(taskUpdateId, mentionedUserId);
  }

  @Override
  public boolean isNew() {
    return isNew;
  }

  @PostLoad
  @PostPersist
  void markNotNew() {
    isNew = false;
  }
}
