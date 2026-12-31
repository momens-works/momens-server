package works.momens.server.context.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.context.EntityRelationCommand;
import works.momens.server.context.EntityRelationWriter;
import works.momens.server.context.EntityType;
import works.momens.server.context.RelationType;
import works.momens.server.outbox.OutboxAppender;
import works.momens.server.workspace.WorkspaceSeedSql;

/** 두 요청이 서로 다른 커넥션에서 커밋해야 하므로 테스트 트랜잭션 없이 실행하고, 만든 행은 직접 지웁니다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(EntityRelationWriterImpl.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class EntityRelationConcurrentLinkIntegrationTest extends AbstractPostgresIntegrationTest {

  @MockitoBean private OutboxAppender outbox;
  @Autowired private EntityRelationWriter entityRelationWriter;
  @Autowired private TestEntityManager entityManager;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private PlatformTransactionManager transactionManager;

  @Test
  @DisplayName("같은 연결을 동시에 만들면 두 요청이 모두 성공하고 같은 연결을 돌려준다")
  void returnsSameRelationWhenLinkedConcurrently() throws Exception {
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    UUID workspaceId =
        tx.execute(
            status -> WorkspaceSeedSql.insertWorkspace(entityManager, "ws-" + UUID.randomUUID()));
    EntityRelationCommand command =
        new EntityRelationCommand(
            workspaceId,
            EntityType.TASK,
            UUID.randomUUID(),
            RelationType.LINKED_TO,
            EntityType.MEMORY,
            UUID.randomUUID());
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<UUID> second =
          tx.execute(status -> {
            entityRelationWriter.link(command);
            Integer firstPid =
                jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
            Future<UUID> request =
                executor.submit(() ->
                    new TransactionTemplate(transactionManager)
                        .execute(ignored -> entityRelationWriter.link(command)));
            awaitDoneOrBlockedBy(request, firstPid);
            return request;
          });

      UUID secondId = second.get(10, TimeUnit.SECONDS);

      assertThat(
              jdbcTemplate.queryForList(
                  "SELECT id FROM entity_relations WHERE workspace_id = ?",
                  UUID.class,
                  workspaceId))
          .containsExactly(secondId);
      verify(outbox)
          .appendWithIdempotencyKey(
              eq(workspaceId),
              eq("entity_relation"),
              eq(secondId.toString()),
              eq("entity_relation.linked"),
              eq(Map.of()),
              anyString());
    } finally {
      executor.shutdownNow();
      jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
    }
  }

  /** 두 번째 요청이 끝나거나 첫 번째 트랜잭션을 기다리는 상태가 될 때까지 기다립니다. */
  private void awaitDoneOrBlockedBy(Future<?> request, int pid) {
    TransactionTemplate probe = new TransactionTemplate(transactionManager);
    probe.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (System.nanoTime() < deadline) {
      Integer blocked =
          probe.execute(status ->
              jdbcTemplate.queryForObject(
                  "SELECT count(*) FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))",
                  Integer.class,
                  pid));
      if (request.isDone() || blocked > 0) {
        return;
      }
      try {
        Thread.sleep(20);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("잠금 대기 확인 중 중단", e);
      }
    }
    throw new IllegalStateException("두 번째 연결 요청이 끝나지도, 첫 번째 트랜잭션을 기다리지도 않았습니다");
  }
}
