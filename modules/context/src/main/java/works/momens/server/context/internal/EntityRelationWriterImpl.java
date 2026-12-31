package works.momens.server.context.internal;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.context.EntityRelationCommand;
import works.momens.server.context.EntityRelationWriter;
import works.momens.server.outbox.OutboxAppender;

@Service
@RequiredArgsConstructor
class EntityRelationWriterImpl implements EntityRelationWriter {

  private final EntityManager entityManager;
  private final OutboxAppender outbox;

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public UUID link(EntityRelationCommand command) {
    ExistingRelation existing = find(command);
    if (existing == null) {
      UUID relationId = UUID.randomUUID();
      if (insertIfAbsent(relationId, command)) {
        publish(command.workspaceId(), relationId, "entity_relation.linked");
        return relationId;
      }
      // 다른 트랜잭션이 같은 연결을 먼저 커밋했으므로 그 행을 다시 조회합니다.
      existing = find(command);
    }
    if (existing.deletedAt() != null && restore(existing.id())) {
      publish(command.workspaceId(), existing.id(), "entity_relation.linked");
    }
    return existing.id();
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean unlink(EntityRelationCommand command) {
    List<?> removedIds =
        entityManager
            .createNativeQuery(
                """
                UPDATE entity_relations SET deleted_at = :now, updated_at = :now
                WHERE workspace_id = :workspaceId AND from_entity_type = :fromType
                  AND from_entity_id = :fromId AND relation_type = :relationType
                  AND to_entity_type = :toType AND to_entity_id = :toId
                  AND deleted_at IS NULL
                RETURNING id
                """)
            .setParameter("now", Instant.now())
            .setParameter("workspaceId", command.workspaceId())
            .setParameter("fromType", command.fromEntityType().name())
            .setParameter("fromId", command.fromEntityId())
            .setParameter("relationType", command.relationType().name())
            .setParameter("toType", command.toEntityType().name())
            .setParameter("toId", command.toEntityId())
            .getResultList();
    for (Object removedId : removedIds) {
      publish(command.workspaceId(), (UUID) removedId, "entity_relation.unlinked");
    }
    return !removedIds.isEmpty();
  }

  private void publish(UUID workspaceId, UUID relationId, String eventType) {
    outbox.appendWithIdempotencyKey(
        workspaceId,
        "entity_relation",
        relationId.toString(),
        eventType,
        Map.of(),
        eventType + ":" + relationId + ":" + UUID.randomUUID());
  }

  /** 같은 연결을 만드는 다른 트랜잭션이 있으면 끝날 때까지 기다리고, 그 트랜잭션이 커밋했으면 저장하지 않습니다. */
  private boolean insertIfAbsent(UUID relationId, EntityRelationCommand command) {
    int inserted =
        entityManager
            .createNativeQuery(
                """
                INSERT INTO entity_relations (
                    id, workspace_id, from_entity_type, from_entity_id, relation_type,
                    to_entity_type, to_entity_id, created_at, updated_at)
                VALUES (:id, :workspaceId, :fromType, :fromId, :relationType,
                        :toType, :toId, :now, :now)
                ON CONFLICT (workspace_id, from_entity_type, from_entity_id, relation_type,
                             to_entity_type, to_entity_id)
                    WHERE deleted_at IS NULL
                DO NOTHING
                """)
            .setParameter("id", relationId)
            .setParameter("workspaceId", command.workspaceId())
            .setParameter("fromType", command.fromEntityType().name())
            .setParameter("fromId", command.fromEntityId())
            .setParameter("relationType", command.relationType().name())
            .setParameter("toType", command.toEntityType().name())
            .setParameter("toId", command.toEntityId())
            .setParameter("now", Instant.now())
            .executeUpdate();
    return inserted > 0;
  }

  private boolean restore(UUID relationId) {
    return entityManager
            .createNativeQuery(
                "UPDATE entity_relations SET deleted_at = NULL, updated_at = :now WHERE id = :id AND deleted_at IS NOT NULL")
            .setParameter("now", Instant.now())
            .setParameter("id", relationId)
            .executeUpdate()
        > 0;
  }

  /** 활성 행이 있는데 삭제된 행을 되살리면 유일 인덱스를 위반하므로 활성 행을 먼저 찾습니다. */
  private ExistingRelation find(EntityRelationCommand command) {
    List<?> rows =
        entityManager
            .createNativeQuery(
                """
                SELECT id, deleted_at FROM entity_relations
                WHERE workspace_id = :workspaceId AND from_entity_type = :fromType
                  AND from_entity_id = :fromId AND relation_type = :relationType
                  AND to_entity_type = :toType AND to_entity_id = :toId
                ORDER BY (deleted_at IS NULL) DESC, created_at DESC LIMIT 1
                """)
            .setParameter("workspaceId", command.workspaceId())
            .setParameter("fromType", command.fromEntityType().name())
            .setParameter("fromId", command.fromEntityId())
            .setParameter("relationType", command.relationType().name())
            .setParameter("toType", command.toEntityType().name())
            .setParameter("toId", command.toEntityId())
            .getResultList();
    if (rows.isEmpty()) {
      return null;
    }
    Object[] row = (Object[]) rows.getFirst();
    return new ExistingRelation((UUID) row[0], row[1]);
  }

  /** {@code deletedAt}은 null 여부만 보므로 JDBC가 돌려주는 타입 그대로 담습니다. */
  private record ExistingRelation(UUID id, Object deletedAt) {}
}
