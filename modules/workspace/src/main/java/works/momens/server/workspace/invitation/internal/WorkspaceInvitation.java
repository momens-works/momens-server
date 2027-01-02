package works.momens.server.workspace.invitation.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import works.momens.server.common.persistence.BaseEntity;
import works.momens.server.workspace.invitation.InvitationStatus;

/**
 * 워크스페이스 초대를 나타냅니다.
 *
 * <p>식별자와 감사 필드는 {@link BaseEntity}에서 관리합니다.
 *
 * <p>초대 생성 경로에서는 이 엔티티를 직접 사용하지 않습니다. 대기 중인 초대가 있으면 기존 행을 덮어쓰는 단일 쿼리가 필요하지만 이를 JPA로 표현하기 어려워 해당 쿼리만
 * 별도로 처리합니다. 재발송, 폐기, 발송 기록도 조건을 포함한 단일 UPDATE 쿼리로 처리하며, 조회한 엔티티의 상태를 변경하는 방식으로 반영하는 것은 수락뿐입니다.
 */
@Getter
@Entity
@Table(name = "workspace_invitations")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class WorkspaceInvitation extends BaseEntity {

  @Column(name = "workspace_id", nullable = false, columnDefinition = "uuid")
  private UUID workspaceId;

  @Column(nullable = false)
  private String email;

  @Column(nullable = false)
  private String role;

  @Column(name = "inviter_id", columnDefinition = "uuid")
  private UUID inviterId;

  @Column(name = "token_hash", nullable = false)
  private String tokenHash;

  @Column(nullable = false)
  private String status;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "accepted_at")
  private Instant acceptedAt;

  @Column(name = "accepted_by_user_id", columnDefinition = "uuid")
  private UUID acceptedByUserId;

  @Column(name = "revoked_at")
  private Instant revokedAt;

  @Column(name = "revoked_by_user_id", columnDefinition = "uuid")
  private UUID revokedByUserId;

  @Column(name = "last_sent_at")
  private Instant lastSentAt;

  void markAccepted(UUID acceptedByUserId, Instant acceptedAt) {
    this.status = InvitationStatus.ACCEPTED.value();
    this.acceptedByUserId = acceptedByUserId;
    this.acceptedAt = acceptedAt;
  }

  InvitationStatus effectiveStatus(Instant now) {
    InvitationStatus stored = InvitationStatus.from(status).orElseThrow();
    if (stored == InvitationStatus.PENDING && !now.isBefore(expiresAt)) {
      return InvitationStatus.EXPIRED;
    }
    return stored;
  }
}
