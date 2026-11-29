package works.momens.server.minsu.digest;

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

@Getter
@Entity(name = "SignalDigestGeneration")
@Table(name = "minsu_signal_digest_generations")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class SignalDigestGeneration extends BaseEntity {

  @Column(name = "workspace_id", nullable = false, columnDefinition = "uuid")
  private UUID workspaceId;

  @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
  private UUID projectId;

  @Column(name = "covered_from", nullable = false)
  private Instant coveredFrom;

  @Column(name = "covered_to", nullable = false)
  private Instant coveredTo;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "input_snapshot", nullable = false, columnDefinition = "jsonb")
  private String inputSnapshot;

  @Column(name = "summary")
  private String summary;

  @Column(nullable = false)
  private String status;

  @Column(name = "completion_reason")
  private String completionReason;

  @Column(name = "input_version", nullable = false)
  private int inputVersion;

  @Column(name = "claimed_version")
  private Integer claimedVersion;

  @Column(name = "attempt_count", nullable = false)
  private int attemptCount;

  @Column(name = "claim_token", columnDefinition = "uuid")
  private UUID claimToken;

  @Column(name = "lease_expires_at")
  private Instant leaseExpiresAt;

  @Column(name = "next_attempt_at", nullable = false)
  private Instant nextAttemptAt;

  static boolean hasEnded(Instant coveredTo, Instant now) {
    return !now.isBefore(coveredTo);
  }

  void enroll(String inputSnapshot, Instant enrolledAt) {
    this.inputSnapshot = inputSnapshot;
    this.inputVersion++;
    // 진행 중인 생성 작업은 새로운 입력이 접수되더라도 기존 재시도 정책을 유지합니다. provider 장애 상황에서 입력이 추가될 때마다 재시도 제한이 무력화되는 것을
    // 방지하기 위해서입니다.
    if (isCompleted()) {
      this.status = GenerationStatus.PENDING.value();
      this.completionReason = null;
      this.attemptCount = 0;
      this.nextAttemptAt = enrolledAt;
    }
  }

  private boolean isCompleted() {
    return GenerationStatus.COMPLETED.value().equals(status);
  }
}
