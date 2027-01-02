package works.momens.server.workspace.invitation.internal;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface WorkspaceInvitationRepository extends JpaRepository<WorkspaceInvitation, UUID> {

  List<WorkspaceInvitation> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);

  Optional<WorkspaceInvitation> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

  /**
   * 초대 수락은 초대 조회부터 멤버 등록까지 하나의 트랜잭션으로 처리합니다.
   *
   * <p>같은 토큰으로 동시에 들어온 요청이 모두 검증을 통과하지 않도록 초대 행에 lock을 건 상태로 조회합니다.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<WorkspaceInvitation> findByTokenHash(String tokenHash);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          UPDATE workspace_invitations
          SET token_hash = :tokenHash, status = 'pending', revoked_at = NULL, revoked_by_user_id = NULL,
              expires_at = :expiresAt, last_sent_at = NULL, updated_at = :now
          WHERE id = :id AND status <> 'accepted'
          """,
      nativeQuery = true)
  int rotateToken(
      @Param("id") UUID id,
      @Param("tokenHash") String tokenHash,
      @Param("expiresAt") Instant expiresAt,
      @Param("now") Instant now);

  /**
   * 수락되지 않은 초대를 폐기합니다. 이미 폐기된 초대는 처음 폐기한 사용자와 시각을 유지합니다.
   *
   * <p>이미 폐기된 행도 갱신 대상에 포함하므로, 존재하는 초대에서 0행은 수락된 초대라는 뜻입니다. 또한 갱신한 행의 lock이 트랜잭션이 끝날 때까지 유지되어, 폐기
   * 결과를 다시 읽기 전에 재발송이 초대를 대기 상태로 되돌리지 못합니다.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          UPDATE workspace_invitations
          SET status = 'revoked',
              revoked_at = CASE WHEN status = 'revoked' THEN revoked_at ELSE :now END,
              revoked_by_user_id =
                  CASE WHEN status = 'revoked' THEN revoked_by_user_id ELSE :revokerUserId END,
              updated_at = CASE WHEN status = 'revoked' THEN updated_at ELSE :now END
          WHERE id = :id AND status <> 'accepted'
          """,
      nativeQuery = true)
  int revoke(
      @Param("id") UUID id, @Param("revokerUserId") UUID revokerUserId, @Param("now") Instant now);

  /**
   * 인증번호로 초대를 수락한 사용자는 프로필 이메일과 초대받은 이메일이 다를 수 있습니다. 이전에 받은 초대로 워크스페이스에 다시 참여하지 못하도록 두 이메일로 발송된 대기
   * 중인 초대를 모두 폐기합니다.
   *
   * <p>멤버 제거와 회원 탈퇴가 동시에 진행되더라도 잠금 순서의 차이로 인한 데드락이 발생하지 않도록 일관된 잠금 순서를 유지합니다.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          UPDATE workspace_invitations
          SET status = 'revoked', revoked_at = :now, revoked_by_user_id = :revokerUserId,
              updated_at = :now
          WHERE id IN (
              SELECT pending.id
              FROM workspace_invitations pending
              WHERE pending.workspace_id = :workspaceId AND pending.status = 'pending'
                AND (lower(pending.email) = :email
                  OR EXISTS (
                      SELECT 1
                      FROM workspace_invitations accepted
                      WHERE accepted.workspace_id = pending.workspace_id
                        AND accepted.accepted_by_user_id = :inviteeUserId
                        AND lower(accepted.email) = lower(pending.email)))
              ORDER BY pending.id
              FOR UPDATE)
          """,
      nativeQuery = true)
  int revokePendingOfInvitee(
      @Param("workspaceId") UUID workspaceId,
      @Param("inviteeUserId") UUID inviteeUserId,
      @Param("email") String email,
      @Param("revokerUserId") UUID revokerUserId,
      @Param("now") Instant now);

  /**
   * 초대를 수락한 이메일은 해당 워크스페이스 내에서만 유효한 참여 이력으로 취급합니다. 다른 워크스페이스에서 동일한 이메일로 발송한 초대는 다른 사용자를 대상으로 할 수
   * 있으므로 폐기 대상에 포함하지 않습니다.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          UPDATE workspace_invitations
          SET status = 'revoked', revoked_at = :now, revoked_by_user_id = :revokerUserId,
              updated_at = :now
          WHERE id IN (
              SELECT pending.id
              FROM workspace_invitations pending
              WHERE pending.status = 'pending'
                AND (lower(pending.email) = :email
                  OR EXISTS (
                      SELECT 1
                      FROM workspace_invitations accepted
                      WHERE accepted.workspace_id = pending.workspace_id
                        AND accepted.accepted_by_user_id = :inviteeUserId
                        AND lower(accepted.email) = lower(pending.email)))
              ORDER BY pending.id
              FOR UPDATE)
          """,
      nativeQuery = true)
  void revokeAllPendingOfInvitee(
      @Param("inviteeUserId") UUID inviteeUserId,
      @Param("email") String email,
      @Param("revokerUserId") UUID revokerUserId,
      @Param("now") Instant now);

  /**
   * 메일로 보낸 토큰이 아직 현재 토큰일 때만 발송 시각을 기록합니다.
   *
   * <p>메일을 보내는 사이 다른 재발송이 토큰을 바꿨다면, 먼저 보낸 메일의 링크는 이미 무효이므로 0행이 갱신되고 발송 시각은 비어 있는 상태로 남습니다.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          UPDATE workspace_invitations
          SET last_sent_at = :sentAt, updated_at = :sentAt
          WHERE id = :id AND token_hash = :tokenHash
          """,
      nativeQuery = true)
  int markSent(
      @Param("id") UUID id, @Param("tokenHash") String tokenHash, @Param("sentAt") Instant sentAt);
}
