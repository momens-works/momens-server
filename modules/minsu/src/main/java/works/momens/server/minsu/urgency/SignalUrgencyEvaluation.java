package works.momens.server.minsu.urgency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import works.momens.server.common.persistence.BaseEntity;
import works.momens.server.minsu.SignalUrgency;

@Getter
@Entity
@Table(name = "minsu_signal_urgency_evaluations")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class SignalUrgencyEvaluation extends BaseEntity {

  @Column(name = "workspace_id", nullable = false, columnDefinition = "uuid")
  private UUID workspaceId;

  @Column(name = "signal_id", nullable = false, columnDefinition = "uuid")
  private UUID signalId;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "input_snapshot", nullable = false, columnDefinition = "jsonb")
  private String inputSnapshot;

  @Column(name = "urgency")
  private String urgency;

  @Column(nullable = false)
  private String status;

  @Column(name = "attempt_count", nullable = false)
  private int attemptCount;

  @Column(name = "claim_token", columnDefinition = "uuid")
  private UUID claimToken;

  @Column(name = "lease_expires_at")
  private Instant leaseExpiresAt;

  @Column(name = "next_attempt_at", nullable = false)
  private Instant nextAttemptAt;

  void claim(UUID claimToken, Instant leaseExpiresAt) {
    this.attemptCount++;
    this.status = EvaluationStatus.PROCESSING.value();
    this.claimToken = claimToken;
    this.leaseExpiresAt = leaseExpiresAt;
  }

  boolean isClaimedBy(UUID claimToken) {
    return claimToken.equals(this.claimToken);
  }

  boolean isExhausted(int maxAttempts) {
    return attemptCount >= maxAttempts;
  }

  void scheduleRetry(Instant nextAttemptAt) {
    release(EvaluationStatus.PENDING);
    this.nextAttemptAt = nextAttemptAt;
  }

  void complete(SignalUrgency urgency) {
    release(EvaluationStatus.EVALUATED);
    this.urgency = urgency.value();
  }

  void fail() {
    release(EvaluationStatus.FAILED);
  }

  private void release(EvaluationStatus status) {
    this.status = status.value();
    this.claimToken = null;
    this.leaseExpiresAt = null;
  }
}
