package works.momens.server.workspace.invitation.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import works.momens.server.common.persistence.BaseEntity;

/**
 * 초대별 인증번호와 발송 횟수, 입력 실패 횟수를 관리합니다.
 *
 * <p>동일한 초대에 대한 요청이 동시에 처리되더라도 발송 및 입력 횟수 제한을 초과하지 않도록, 해당 초대에 대한 잠금이 유지되는 트랜잭션 내에서 조회하고 변경해야 합니다.
 */
@Entity
@Table(name = "workspace_invitation_verifications")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class WorkspaceInvitationVerification extends BaseEntity {

  static final Duration CODE_TIME_TO_LIVE = Duration.ofMinutes(10);
  static final Duration RESEND_INTERVAL = Duration.ofSeconds(60);
  static final int MAX_SENT_COUNT = 5;
  static final int MAX_FAILED_COUNT = 10;

  @Column(name = "invitation_id", nullable = false, columnDefinition = "uuid")
  private UUID invitationId;

  @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
  private UUID userId;

  @Column(name = "invitation_token_hash", nullable = false)
  private String invitationTokenHash;

  @Column(name = "code_hash", nullable = false)
  private String codeHash;

  @Column(name = "sent_count", nullable = false)
  private int sentCount;

  @Column(name = "failed_count", nullable = false)
  private int failedCount;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "resend_available_at", nullable = false)
  private Instant resendAvailableAt;

  WorkspaceInvitationVerification(UUID invitationId, String invitationTokenHash) {
    this.invitationId = invitationId;
    this.invitationTokenHash = invitationTokenHash;
  }

  /** 발송 횟수와 입력 실패 횟수는 관리자가 초대를 다시 보내 새로운 초대 링크가 발급된 경우에만 초기화합니다. */
  void resetIfTokenChanged(String currentTokenHash) {
    if (currentTokenHash.equals(invitationTokenHash)) {
      return;
    }
    invitationTokenHash = currentTokenHash;
    sentCount = 0;
    failedCount = 0;
    resendAvailableAt = null;
  }

  /**
   * 인증번호는 발송을 요청한 사용자와 발급 당시의 초대 링크에 대해서만 유효합니다. 다른 계정으로 로그인하거나 관리자가 초대를 다시 보내 새로운 초대 링크를 발급하면 기존
   * 인증번호를 사용할 수 없습니다.
   */
  boolean isUsableBy(UUID userId, String currentTokenHash, Instant now) {
    return userId.equals(this.userId)
        && currentTokenHash.equals(invitationTokenHash)
        && now.isBefore(expiresAt);
  }

  boolean verify(String codeHash) {
    boolean matched =
        MessageDigest.isEqual(
            codeHash.getBytes(StandardCharsets.UTF_8),
            this.codeHash.getBytes(StandardCharsets.UTF_8));
    if (!matched) {
      failedCount++;
    }
    return matched;
  }

  boolean isFailureLimitReached() {
    return failedCount >= MAX_FAILED_COUNT;
  }

  boolean isSendLimitReached() {
    return sentCount >= MAX_SENT_COUNT;
  }

  boolean isResendTooSoon(Instant now) {
    return resendAvailableAt != null && now.isBefore(resendAvailableAt);
  }

  /** 인증번호를 재발송하더라도 입력 횟수 제한을 우회할 수 없도록 기존 입력 실패 횟수를 유지합니다. */
  void issueCode(UUID userId, String codeHash, Instant now) {
    this.userId = userId;
    this.codeHash = codeHash;
    this.sentCount++;
    this.expiresAt = now.plus(CODE_TIME_TO_LIVE);
    this.resendAvailableAt = now.plus(RESEND_INTERVAL);
  }

  /**
   * 메일 발송에 실패한 요청은 발송 횟수와 재발송 간격 제한에 포함하지 않습니다. 이후 발급된 인증번호와 발송 기록에는 영향을 주지 않습니다.
   *
   * <p>응답 시간 초과로 발송에 실패했더라도 실제로 메일이 전달되었을 수 있으므로, 해당 인증번호의 유효성은 유지합니다.
   */
  void cancelSend(String codeHash, Instant now) {
    if (!codeHash.equals(this.codeHash)) {
      return;
    }
    sentCount--;
    resendAvailableAt = now;
  }
}
