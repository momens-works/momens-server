package works.momens.server.context.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.context.EntityRelationCommand;
import works.momens.server.context.EntityRelationWriter;
import works.momens.server.context.EntityType;
import works.momens.server.context.RelationType;
import works.momens.server.outbox.OutboxAppender;
import works.momens.server.workspace.WorkspaceSeedSql;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(EntityRelationWriterImpl.class)
@Transactional(propagation = Propagation.REQUIRED)
class EntityRelationWriterIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private EntityRelationWriter entityRelationWriter;
  @MockitoBean private OutboxAppender outbox;
  @Autowired private TestEntityManager entityManager;
  @Autowired private JdbcTemplate jdbcTemplate;

  private final UUID fromId = UUID.randomUUID();
  private final UUID toId = UUID.randomUUID();
  private UUID workspaceId;

  @BeforeEach
  void insertWorkspace() {
    workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "ws-" + UUID.randomUUID());
  }

  @Test
  @DisplayName("연결이 없으면 새로 만든다")
  void createsRelationWhenAbsent() {
    UUID relationId = entityRelationWriter.link(command());

    assertThat(relationIds()).containsExactly(relationId);
    assertThat(deletedAt(relationId)).isNull();
  }

  @Test
  @DisplayName("연결은 검색 서버가 읽는 레거시 가중치와 근거 목록 및 메타데이터를 저장할 수 있다")
  void supportsRetrievalColumns() {
    UUID id = entityRelationWriter.link(command());
    int changed =
        entityManager
            .getEntityManager()
            .createNativeQuery(
                """
                UPDATE entity_relations SET weight=0.5,source_ref_ids=ARRAY[cast(:ref AS uuid)],metadata='{}'::jsonb
                WHERE id=:id
                """)
            .setParameter("id", id)
            .setParameter("ref", UUID.randomUUID())
            .executeUpdate();
    assertThat(changed).isOne();
  }

  @Test
  @DisplayName("같은 연결이 이미 살아 있으면 중복 행을 만들지 않는다")
  void reusesLiveRelation() {
    UUID first = entityRelationWriter.link(command());

    UUID second = entityRelationWriter.link(command());

    assertThat(second).isEqualTo(first);
    assertThat(relationIds()).containsExactly(first);
  }

  @Test
  @DisplayName("소프트 삭제된 연결은 새로 만들지 않고 되살린다")
  void revivesSoftDeletedRelation() {
    UUID first = entityRelationWriter.link(command());
    entityRelationWriter.unlink(command());

    UUID second = entityRelationWriter.link(command());

    assertThat(second).isEqualTo(first);
    assertThat(relationIds()).containsExactly(first);
    assertThat(deletedAt(first)).isNull();
    verify(outbox, times(2))
        .appendWithIdempotencyKey(
            eq(workspaceId),
            eq("entity_relation"),
            eq(first.toString()),
            eq("entity_relation.linked"),
            eq(Map.of()),
            anyString());
  }

  @Test
  @DisplayName("삭제된 행이 더 최근이어도 살아 있는 연결을 돌려준다")
  void prefersLiveRelationOverNewerSoftDeletedOne() {
    Instant now = Instant.now();
    UUID live = insertRelation(now.minusSeconds(60), null);
    UUID deleted = insertRelation(now, now);

    UUID linked = entityRelationWriter.link(command());

    assertThat(linked).isEqualTo(live);
    assertThat(deletedAt(deleted)).isNotNull();
  }

  @Test
  @DisplayName("마이그레이션은 중복된 활성 연결 중 가장 최근 행만 남기고 유일 인덱스를 만든다")
  void migrationKeepsLatestOfDuplicateLiveRelations() throws IOException {
    jdbcTemplate.execute("DROP INDEX uq_entity_relations_active");
    Instant now = Instant.now();
    UUID oldest = insertRelation(now.minusSeconds(120), null);
    UUID older = insertRelation(now.minusSeconds(60), null);
    UUID latest = insertRelation(now, null);
    Instant alreadyDeletedAt = Instant.parse("2026-01-01T00:00:00Z");
    UUID alreadyDeleted = insertRelation(now.plusSeconds(60), alreadyDeletedAt);

    jdbcTemplate.execute(
        new ClassPathResource(
                "db/migration/V20261228180000__add_active_entity_relation_unique_index.sql")
            .getContentAsString(StandardCharsets.UTF_8));

    assertThat(deletedAt(latest)).isNull();
    assertThat(deletedAt(oldest)).isNotNull();
    assertThat(deletedAt(older)).isNotNull();
    assertThat(deletedAt(alreadyDeleted)).isEqualTo(alreadyDeletedAt);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE indexname = 'uq_entity_relations_active'",
                Integer.class))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("연결 종류가 다르면 별개의 연결로 만든다")
  void separatesDifferentRelationTypes() {
    UUID resolves = entityRelationWriter.link(command());

    UUID references =
        entityRelationWriter.link(
            new EntityRelationCommand(
                workspaceId,
                EntityType.MEMORY,
                fromId,
                RelationType.LINKED_TO,
                EntityType.MEMORY,
                toId));

    assertThat(references).isNotEqualTo(resolves);
    assertThat(relationIds()).containsExactlyInAnyOrder(resolves, references);
  }

  @Test
  @DisplayName("삭제되지 않은 연결을 지우면 행은 남기고 삭제 시각만 채운다")
  void softDeletesLiveRelation() {
    UUID relationId = entityRelationWriter.link(command());

    boolean removed = entityRelationWriter.unlink(command());

    assertThat(removed).isTrue();
    assertThat(relationIds()).containsExactly(relationId);
    assertThat(deletedAt(relationId)).isNotNull();
  }

  @Test
  @DisplayName("지울 연결이 없으면 아무것도 지우지 않았다고 알린다")
  void reportsNothingRemovedWhenRelationAbsent() {
    boolean removed = entityRelationWriter.unlink(command());

    assertThat(removed).isFalse();
    assertThat(relationIds()).isEmpty();
  }

  @Test
  @DisplayName("이미 지운 연결을 다시 지우면 아무것도 지우지 않았다고 알린다")
  void reportsNothingRemovedWhenRelationAlreadySoftDeleted() {
    UUID relationId = entityRelationWriter.link(command());
    entityRelationWriter.unlink(command());

    boolean removed = entityRelationWriter.unlink(command());

    assertThat(removed).isFalse();
    assertThat(relationIds()).containsExactly(relationId);
    verify(outbox)
        .appendWithIdempotencyKey(
            eq(workspaceId),
            eq("entity_relation"),
            eq(relationId.toString()),
            eq("entity_relation.unlinked"),
            eq(Map.of()),
            anyString());
  }

  private UUID insertRelation(Instant createdAt, Instant deletedAt) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO entity_relations (id, workspace_id, from_entity_type, from_entity_id,"
            + " relation_type, to_entity_type, to_entity_id, created_at, deleted_at)"
            + " VALUES (?, ?, 'MEMORY', ?, 'RESOLVES', 'MEMORY', ?, ?, ?)",
        id,
        workspaceId,
        fromId,
        toId,
        Timestamp.from(createdAt),
        deletedAt == null ? null : Timestamp.from(deletedAt));
    return id;
  }

  private EntityRelationCommand command() {
    return new EntityRelationCommand(
        workspaceId, EntityType.MEMORY, fromId, RelationType.RESOLVES, EntityType.MEMORY, toId);
  }

  private List<UUID> relationIds() {
    @SuppressWarnings("unchecked")
    List<UUID> ids =
        entityManager
            .getEntityManager()
            .createNativeQuery(
                "SELECT id FROM entity_relations WHERE workspace_id = ?1 ORDER BY created_at")
            .setParameter(1, workspaceId)
            .getResultList();
    return ids;
  }

  private Object deletedAt(UUID relationId) {
    return entityManager
        .getEntityManager()
        .createNativeQuery("SELECT deleted_at FROM entity_relations WHERE id = ?1")
        .setParameter(1, relationId)
        .getSingleResult();
  }
}
