package works.momens.server.signal.consume;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** consumer별 outbox 소비 위치를 관리합니다. 각 consumer는 독립적으로 이벤트 처리 상태를 유지합니다. */
@Getter
@Entity
@Table(name = "signal_consumer_offsets")
@EntityListeners(AuditingEntityListener.class)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class SignalConsumerOffset {

  @Id
  @Column(name = "consumer_name")
  private String consumerName;

  @Column(name = "last_outbox_id", nullable = false)
  private long lastOutboxId;

  @LastModifiedDate
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  void advanceTo(long outboxId) {
    this.lastOutboxId = outboxId;
  }
}
