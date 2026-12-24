package works.momens.server.memory.internal;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.context.EntityRelationCommand;
import works.momens.server.context.EntityRelationReader;
import works.momens.server.context.EntityRelationWriter;
import works.momens.server.context.EntityType;
import works.momens.server.context.RelationType;
import works.momens.server.memory.ConfirmedMemoryDetail;
import works.momens.server.memory.ConfirmedMemoryStatus;
import works.momens.server.memory.MemoryCandidateStatus;
import works.momens.server.memory.MemoryErrorCode;
import works.momens.server.memory.MemoryWriter;
import works.momens.server.outbox.OutboxAppender;
import works.momens.server.workspace.label.LabelAllocator;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;

/**
 * 부분 UPDATE·후보 값 복사·행 잠금이 필요해 네이티브 SQL을 사용합니다. 새 행만 생성하는 {@link ConfirmedMemoryCreatorImpl}은 엔티티를
 * 사용합니다.
 *
 * <p>입력 검증(400) → 후보·메모리 존재 및 소속 조회(404) → 멤버십(403) → 잠금 → 상태(409) 순서를 지켜 비멤버에게 후보 상태를 노출하지 않습니다.
 *
 * <p>검색 반영은 outbox를 소비하는 worker가 담당합니다. reject·merge·expire는 이벤트를 발행하지 않습니다.
 */
@Service
@RequiredArgsConstructor
class MemoryWriterImpl implements MemoryWriter {

  private static final String ACTION_CONFIRM = "CONFIRM";
  private static final String ACTION_EDIT_AND_CONFIRM = "EDIT_AND_CONFIRM";
  private static final String ACTION_REJECT = "REJECT";
  private static final String ACTION_MERGE = "MERGE";
  private static final String ACTION_EXPIRE = "EXPIRE";
  private static final String AGGREGATE_MEMORY = "memory";
  private static final String EVENT_CONFIRMED = "memory.confirmed";
  private static final String EVENT_UPDATED = "memory.updated";

  private final EntityManager entityManager;
  private final WorkspaceMembershipReader workspaceMembershipReader;
  private final LabelAllocator labelAllocator;
  private final EntityRelationWriter relationWriter;
  private final EntityRelationReader relationReader;
  private final ConfirmedMemoryRepository memoryRepository;
  private final OutboxAppender outboxAppender;

  @Override
  @Transactional
  public ConfirmedMemoryDetail confirm(UUID candidateId, UUID userId) {
    return confirmInternal(candidateId, userId, null, ACTION_CONFIRM);
  }

  @Override
  @Transactional
  public ConfirmedMemoryDetail editAndConfirm(UUID candidateId, UUID userId, CandidateEdits edits) {
    return confirmInternal(candidateId, userId, edits, ACTION_EDIT_AND_CONFIRM);
  }

  private ConfirmedMemoryDetail confirmInternal(
      UUID candidateId, UUID userId, CandidateEdits edits, String actionType) {
    UUID workspaceId = requireCandidateMembership(candidateId, userId);
    lockProposedCandidate(candidateId);

    String label = labelAllocator.allocateMemoryLabel(workspaceId);
    UUID memoryId = UUID.randomUUID();
    Instant now = Instant.now();

    // 비어 있지 않은 편집 필드만 후보 값을 덮어쓰고, 덮어쓴 값만 review action에 남깁니다.
    String editedTitle = edits == null ? null : emptyToNull(edits.title());
    String editedSummary = edits == null ? null : emptyToNull(edits.summary());
    String editedBody = edits == null ? null : emptyToNull(edits.body());

    markCandidateReviewed(candidateId, MemoryCandidateStatus.CONFIRMED, userId, null, now);
    // metadata는 담지 않습니다. 후보 metadata는 워커가 남긴 추출 정보라 확정 메모리로 새어 나가면 안 됩니다.
    entityManager
        .createNativeQuery(
            """
            INSERT INTO confirmed_memories (
                id, workspace_id, label, memory_type, title, summary, body, status,
                source_ref_ids, related_entity_ids, created_from_candidate_id,
                confirmed_by_user_id, confirmed_at, created_at, updated_at)
            SELECT :memoryId, workspace_id, :label, candidate_type,
                   COALESCE(CAST(:title AS TEXT), title),
                   COALESCE(CAST(:summary AS TEXT), summary),
                   COALESCE(CAST(:body AS TEXT), body),
                   :status, source_ref_ids, related_entity_ids, id,
                   :userId, :now, :now, :now
            FROM memory_candidates WHERE id = :candidateId
            """)
        .setParameter("memoryId", memoryId)
        .setParameter("label", label)
        .setParameter("title", editedTitle)
        .setParameter("summary", editedSummary)
        .setParameter("body", editedBody)
        .setParameter("status", ConfirmedMemoryStatus.ACTIVE.name())
        .setParameter("userId", userId)
        .setParameter("now", now)
        .setParameter("candidateId", candidateId)
        .executeUpdate();
    insertReviewAction(
        workspaceId,
        candidateId,
        actionType,
        userId,
        editedTitle,
        editedSummary,
        editedBody,
        null,
        null);
    outboxAppender.append(
        workspaceId,
        AGGREGATE_MEMORY,
        memoryId.toString(),
        EVENT_CONFIRMED,
        Map.of("candidate_id", candidateId.toString()));

    return memoryRepository
        .findDetailById(memoryId)
        .orElseThrow(() -> new BusinessException(MemoryErrorCode.MEMORY_NOT_FOUND));
  }

  @Override
  @Transactional
  public void reject(UUID candidateId, UUID userId, String reason) {
    UUID workspaceId = requireCandidateMembership(candidateId, userId);
    lockProposedCandidate(candidateId);

    String rejectionReason = emptyToNull(reason);
    markCandidateReviewed(
        candidateId, MemoryCandidateStatus.REJECTED, userId, rejectionReason, Instant.now());
    insertReviewAction(
        workspaceId, candidateId, ACTION_REJECT, userId, null, null, null, rejectionReason, null);
  }

  @Override
  @Transactional
  public void merge(UUID candidateId, UUID targetMemoryId, UUID userId) {
    UUID candidateWorkspaceId = findCandidateWorkspace(candidateId);
    UUID targetWorkspaceId = findMemoryWorkspace(targetMemoryId);
    if (!candidateWorkspaceId.equals(targetWorkspaceId)) {
      throw new BusinessException(CommonErrorCode.AUTH_FORBIDDEN);
    }
    requireMembership(candidateWorkspaceId, userId);
    lockProposedCandidate(candidateId);
    lockMemory(targetMemoryId);

    markCandidateReviewed(candidateId, MemoryCandidateStatus.MERGED, userId, null, Instant.now());
    insertReviewAction(
        candidateWorkspaceId,
        candidateId,
        ACTION_MERGE,
        userId,
        null,
        null,
        null,
        null,
        targetMemoryId);
  }

  @Override
  @Transactional
  public void expire(UUID candidateId, UUID userId) {
    UUID workspaceId = requireCandidateMembership(candidateId, userId);
    lockProposedCandidate(candidateId);

    markCandidateReviewed(candidateId, MemoryCandidateStatus.EXPIRED, userId, null, Instant.now());
    insertReviewAction(
        workspaceId, candidateId, ACTION_EXPIRE, userId, null, null, null, null, null);
  }

  @Override
  @Transactional
  public void resolve(UUID resolvedMemoryId, UUID resolvingMemoryId, UUID userId) {
    if (resolvedMemoryId.equals(resolvingMemoryId)) {
      throw new BusinessException(MemoryErrorCode.MEMORY_INVALID_INPUT);
    }
    UUID workspaceId = findMemoryWorkspace(resolvedMemoryId);
    UUID resolvingWorkspaceId = findMemoryWorkspace(resolvingMemoryId);
    if (!workspaceId.equals(resolvingWorkspaceId)) {
      throw new BusinessException(CommonErrorCode.AUTH_FORBIDDEN);
    }
    requireMembership(workspaceId, userId);

    Map<UUID, String> statuses = lockMemoriesInIdOrder(resolvedMemoryId, resolvingMemoryId);
    EntityRelationCommand relation =
        new EntityRelationCommand(
            workspaceId,
            EntityType.MEMORY,
            resolvingMemoryId,
            RelationType.RESOLVES,
            EntityType.MEMORY,
            resolvedMemoryId);
    if (!ConfirmedMemoryStatus.ACTIVE.name().equals(statuses.get(resolvedMemoryId))) {
      // 같은 요청의 재시도는 이미 반영된 결과이므로 성공으로 응답하고 이벤트를 다시 발행하지 않습니다.
      if (ConfirmedMemoryStatus.ARCHIVED.name().equals(statuses.get(resolvedMemoryId))
          && relationReader.isLinked(relation)) {
        return;
      }
      throw new BusinessException(MemoryErrorCode.MEMORY_INVALID_STATE);
    }
    if (!ConfirmedMemoryStatus.ACTIVE.name().equals(statuses.get(resolvingMemoryId))) {
      throw new BusinessException(MemoryErrorCode.MEMORY_INVALID_STATE);
    }

    relationWriter.link(relation);
    entityManager
        .createNativeQuery(
            "UPDATE confirmed_memories SET status = :status, updated_at = :now WHERE id = :id")
        .setParameter("status", ConfirmedMemoryStatus.ARCHIVED.name())
        .setParameter("now", Instant.now())
        .setParameter("id", resolvedMemoryId)
        .executeUpdate();
    outboxAppender.append(
        workspaceId,
        AGGREGATE_MEMORY,
        resolvedMemoryId.toString(),
        EVENT_UPDATED,
        Map.of("resolving_memory_id", resolvingMemoryId.toString()));
  }

  @Override
  @Transactional
  public void deleteSeeded(UUID memoryId, UUID userId) {
    UUID workspaceId = findMemoryWorkspace(memoryId);
    requireMembership(workspaceId, userId);
    lockSeededMemory(memoryId);

    entityManager
        .createNativeQuery(
            "UPDATE confirmed_memories SET deleted_at = :now, updated_at = :now WHERE id = :id")
        .setParameter("now", Instant.now())
        .setParameter("id", memoryId)
        .executeUpdate();
    // worker는 memory.updated를 받으면 행을 다시 읽어 deleted_at이 있는 메모리를 검색에서 제거합니다.
    // 이미 해결된 메모리는 memory.updated를 한 번 발행했으므로 변경 건마다 다른 멱등키를 씁니다.
    outboxAppender.appendWithIdempotencyKey(
        workspaceId,
        AGGREGATE_MEMORY,
        memoryId.toString(),
        EVENT_UPDATED,
        Map.of(),
        EVENT_UPDATED + ":" + memoryId + ":" + UUID.randomUUID());
  }

  private UUID requireCandidateMembership(UUID candidateId, UUID userId) {
    UUID workspaceId = findCandidateWorkspace(candidateId);
    requireMembership(workspaceId, userId);
    return workspaceId;
  }

  private void requireMembership(UUID workspaceId, UUID userId) {
    if (workspaceMembershipReader.roleOf(workspaceId, userId).isEmpty()) {
      throw new BusinessException(CommonErrorCode.AUTH_FORBIDDEN);
    }
  }

  private UUID findCandidateWorkspace(UUID candidateId) {
    return entityManager
        .createQuery("select c.workspaceId from MemoryCandidate c where c.id = :id", UUID.class)
        .setParameter("id", candidateId)
        .getResultStream()
        .findFirst()
        .orElseThrow(() -> new BusinessException(MemoryErrorCode.MEMORY_CANDIDATE_NOT_FOUND));
  }

  private UUID findMemoryWorkspace(UUID memoryId) {
    return entityManager
        .createQuery(
            "select m.workspaceId from ConfirmedMemory m where m.id = :id and m.deletedAt is null",
            UUID.class)
        .setParameter("id", memoryId)
        .getResultStream()
        .findFirst()
        .orElseThrow(() -> new BusinessException(MemoryErrorCode.MEMORY_NOT_FOUND));
  }

  private void lockProposedCandidate(UUID candidateId) {
    List<?> rows =
        entityManager
            .createNativeQuery("SELECT status FROM memory_candidates WHERE id = :id FOR UPDATE")
            .setParameter("id", candidateId)
            .getResultList();
    if (rows.isEmpty()) {
      throw new BusinessException(MemoryErrorCode.MEMORY_CANDIDATE_NOT_FOUND);
    }
    if (!MemoryCandidateStatus.PROPOSED.name().equals(rows.getFirst())) {
      throw new BusinessException(MemoryErrorCode.MEMORY_INVALID_STATE);
    }
  }

  private void lockMemory(UUID memoryId) {
    List<?> rows =
        entityManager
            .createNativeQuery(
                "SELECT id FROM confirmed_memories WHERE id = :id AND deleted_at IS NULL FOR UPDATE")
            .setParameter("id", memoryId)
            .getResultList();
    if (rows.isEmpty()) {
      throw new BusinessException(MemoryErrorCode.MEMORY_NOT_FOUND);
    }
  }

  private void lockSeededMemory(UUID memoryId) {
    List<?> rows =
        entityManager
            .createNativeQuery(
                """
                SELECT metadata ->> 'seeded' FROM confirmed_memories
                WHERE id = :id AND deleted_at IS NULL FOR UPDATE
                """)
            .setParameter("id", memoryId)
            .getResultList();
    if (rows.isEmpty()) {
      throw new BusinessException(MemoryErrorCode.MEMORY_NOT_FOUND);
    }
    if (!"true".equals(rows.getFirst())) {
      throw new BusinessException(MemoryErrorCode.MEMORY_INVALID_STATE);
    }
  }

  /** 반대 방향 요청이 동시에 와도 교착하지 않도록 요청 방향과 무관하게 id 순서로 잠그고, 메모리별 상태를 돌려줍니다. */
  private Map<UUID, String> lockMemoriesInIdOrder(UUID first, UUID second) {
    List<?> rows =
        entityManager
            .createNativeQuery(
                """
                SELECT id, status FROM confirmed_memories
                WHERE id IN (:first, :second) AND deleted_at IS NULL
                ORDER BY id FOR UPDATE
                """)
            .setParameter("first", first)
            .setParameter("second", second)
            .getResultList();
    if (rows.size() != 2) {
      throw new BusinessException(MemoryErrorCode.MEMORY_NOT_FOUND);
    }
    Map<UUID, String> statuses = new HashMap<>();
    for (Object row : rows) {
      Object[] columns = (Object[]) row;
      statuses.put((UUID) columns[0], (String) columns[1]);
    }
    return statuses;
  }

  /** {@code rejection_reason}은 reject가 아닌 액션에서도 함께 갱신되며 그때는 {@code NULL}입니다. */
  private void markCandidateReviewed(
      UUID candidateId,
      MemoryCandidateStatus status,
      UUID reviewerId,
      String rejectionReason,
      Instant now) {
    entityManager
        .createNativeQuery(
            """
            UPDATE memory_candidates
            SET status = :status, reviewed_at = :now, reviewed_by_user_id = :reviewerId,
                rejection_reason = :reason, updated_at = :now
            WHERE id = :id
            """)
        .setParameter("status", status.name())
        .setParameter("now", now)
        .setParameter("reviewerId", reviewerId)
        .setParameter("reason", rejectionReason)
        .setParameter("id", candidateId)
        .executeUpdate();
  }

  private void insertReviewAction(
      UUID workspaceId,
      UUID candidateId,
      String actionType,
      UUID reviewerId,
      String editedTitle,
      String editedSummary,
      String editedBody,
      String rejectionReason,
      UUID mergeTargetMemoryId) {
    entityManager
        .createNativeQuery(
            """
            INSERT INTO review_actions (
                id, workspace_id, candidate_id, action_type, reviewer_user_id,
                edited_title, edited_summary, edited_body, rejection_reason,
                merge_target_memory_id, created_at)
            VALUES (:id, :workspaceId, :candidateId, :actionType, :reviewerId,
                    :title, :summary, :body, :reason, :target, :now)
            """)
        .setParameter("id", UUID.randomUUID())
        .setParameter("workspaceId", workspaceId)
        .setParameter("candidateId", candidateId)
        .setParameter("actionType", actionType)
        .setParameter("reviewerId", reviewerId)
        .setParameter("title", editedTitle)
        .setParameter("summary", editedSummary)
        .setParameter("body", editedBody)
        .setParameter("reason", rejectionReason)
        .setParameter("target", mergeTargetMemoryId)
        .setParameter("now", Instant.now())
        .executeUpdate();
  }

  private static String emptyToNull(String value) {
    return value == null || value.isEmpty() ? null : value;
  }
}
