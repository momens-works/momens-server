package works.momens.server.minsu.digest;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Duration;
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

  void enroll(String inputSnapshot, Instant enrolledAt, Duration exhaustedRetryDelay) {
    this.inputSnapshot = inputSnapshot;
    this.inputVersion++;
    // 진행 중인 생성 작업은 새로운 입력이 접수되더라도 기존 재시도 정책을 유지합니다. provider 장애 상황에서 입력이 추가될 때마다 재시도 제한이 무력화되는 것을
    // 방지하기 위해서입니다.
    if (isCompleted()) {
      // provider 장애가 지속되는 동안 새로운 입력이 접수될 때마다 LLM 호출이 반복되지 않도록 재시도 기회를 다시 부여하더라도 일정한 대기 시간을 보장합니다.
      this.nextAttemptAt =
          CompletionReason.RETRY_EXHAUSTED.value().equals(completionReason)
              ? enrolledAt.plus(exhaustedRetryDelay)
              : enrolledAt;
      this.status = GenerationStatus.PENDING.value();
      this.completionReason = null;
      this.attemptCount = 0;
    }
  }

  void claim(UUID claimToken, Instant leaseExpiresAt) {
    this.attemptCount++;
    this.status = GenerationStatus.PROCESSING.value();
    this.claimToken = claimToken;
    this.leaseExpiresAt = leaseExpiresAt;
    this.claimedVersion = inputVersion;
  }

  boolean isClaimedBy(UUID claimToken) {
    return isProcessing() && claimToken.equals(this.claimToken);
  }

  boolean isExhausted(int maxAttempts) {
    return attemptCount >= maxAttempts;
  }

  boolean isPastDeadline(Instant now) {
    return hasEnded(coveredTo, now);
  }

  void scheduleRetry(Instant nextAttemptAt) {
    this.status = GenerationStatus.PENDING.value();
    releaseClaim();
    this.nextAttemptAt = nextAttemptAt;
  }

  void recordSummary(String summary, Instant now) {
    this.summary = summary;
    if (requeueIfNewerInput(now)) {
      return;
    }
    complete(CompletionReason.GENERATED);
  }

  boolean requeueIfNewerInput(Instant now) {
    if (claimedVersion == null || inputVersion <= claimedVersion) {
      return false;
    }
    // 생성 도중 새로운 입력이 접수되면 해당 입력에 대한 별도의 생성 작업으로 간주하므로 시도 횟수를 초기화합니다.
    this.attemptCount = 0;
    scheduleRetry(now);
    return true;
  }

  void complete(CompletionReason reason) {
    this.status = GenerationStatus.COMPLETED.value();
    this.completionReason = reason.value();
    releaseClaim();
  }

  private void releaseClaim() {
    this.claimToken = null;
    this.leaseExpiresAt = null;
    this.claimedVersion = null;
  }

  private boolean isProcessing() {
    return GenerationStatus.PROCESSING.value().equals(status);
  }

  private boolean isCompleted() {
    return GenerationStatus.COMPLETED.value().equals(status);
  }
}
