package works.momens.server.project.taskupdate.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 댓글이 멘션한 사용자와의 관계입니다. 댓글은 수정 경로가 없으므로 행은 댓글 생성과 함께 추가만 됩니다.
 *
 * <p>{@code created_at}은 DB 기본값 대신 댓글의 생성 시각을 그대로 기록합니다.
 */
@Getter
@Entity
@Table(name = "task_update_mentions")
@IdClass(TaskUpdateMentionId.class)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class TaskUpdateMention {

  @Id
  @Column(name = "task_update_id", columnDefinition = "uuid")
  private UUID taskUpdateId;

  @Id
  @Column(name = "mentioned_user_id", columnDefinition = "uuid")
  private UUID mentionedUserId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  static TaskUpdateMention of(TaskUpdate update, UUID mentionedUserId) {
    TaskUpdateMention mention = new TaskUpdateMention();
    mention.taskUpdateId = update.getId();
    mention.mentionedUserId = mentionedUserId;
    mention.createdAt = update.getCreatedAt();
    return mention;
  }
}
