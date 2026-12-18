package works.momens.server.notification.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.persistence.EntityManager;
import java.lang.ref.Reference;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;

/** 발송 원장 집계 SQL을 실제 PostgreSQL로 검증한다. 스케줄링 타이밍에 의존하지 않도록 {@code refresh()}를 직접 호출한다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
class PushDeliveryMetricsIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final String PENDING = "momens.notification.push.delivery.pending";
  private static final String OLDEST_AGE = "momens.notification.push.delivery.oldest.pending.age";
  private static final String SNAPSHOT_AGE = "momens.notification.push.delivery.snapshot.age";

  @Autowired private PushDeliveryRepository repository;
  @Autowired private EntityManager entityManager;

  @Test
  @DisplayName("첫 스냅샷 전에도 게이지가 0으로 등록돼 있다")
  void preRegistersGaugesBeforeFirstSnapshot() {
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    PushDeliveryMetrics metrics = new PushDeliveryMetrics(repository, meterRegistry);

    assertAll(
        () -> assertThat(gauge(metrics, meterRegistry, PENDING)).isZero(),
        () -> assertThat(gauge(metrics, meterRegistry, OLDEST_AGE)).isZero());
  }

  @Test
  @DisplayName("pending delivery만 세고 가장 오래된 pending의 나이를 낸다")
  void countsOnlyPendingDeliveries() {
    insert(120, "pending");
    insert(0, "pending");
    // 가장 오래된 pending보다 더 오래된 종료 행. 나이 집계가 이걸 집으면 값이 600 쪽으로 튄다.
    insert(600, "sent");
    insert(600, "failed");
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    PushDeliveryMetrics metrics = new PushDeliveryMetrics(repository, meterRegistry);

    metrics.refresh();

    assertAll(
        () -> assertThat(gauge(metrics, meterRegistry, PENDING)).isEqualTo(2),
        () -> assertThat(gauge(metrics, meterRegistry, OLDEST_AGE)).isBetween(115.0, 125.0));
  }

  @Test
  @DisplayName("스냅샷 갱신이 실패하면 나이를 되돌리지 않는다")
  void keepsSnapshotAgeGrowingWhenRefreshFails() throws InterruptedException {
    PushDeliveryRepository failing = mock(PushDeliveryRepository.class);
    when(failing.snapshotPending()).thenThrow(new DataAccessResourceFailureException("DB 장애"));
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    PushDeliveryMetrics metrics = new PushDeliveryMetrics(failing, meterRegistry);
    Thread.sleep(30);
    double beforeFailure = gauge(metrics, meterRegistry, SNAPSHOT_AGE);

    metrics.refresh();

    assertThat(gauge(metrics, meterRegistry, SNAPSHOT_AGE)).isGreaterThan(beforeFailure);
  }

  @Test
  @DisplayName("스냅샷이 갱신되면 나이가 되돌아간다")
  void resetsSnapshotAgeOnRefresh() throws InterruptedException {
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    PushDeliveryMetrics metrics = new PushDeliveryMetrics(repository, meterRegistry);
    Thread.sleep(50);
    double beforeRefresh = gauge(metrics, meterRegistry, SNAPSHOT_AGE);

    metrics.refresh();

    assertThat(gauge(metrics, meterRegistry, SNAPSHOT_AGE))
        .isLessThan(beforeRefresh)
        .isNotNegative();
  }

  // gauge는 관찰 대상 객체를 weak reference로만 참조하므로, 값을 읽은 직후까지 객체를 살려 둔다.
  private double gauge(
      PushDeliveryMetrics metrics, SimpleMeterRegistry meterRegistry, String name) {
    double value = meterRegistry.get(name).gauge().value();
    Reference.reachabilityFence(metrics);
    return value;
  }

  /** {@code NOW()}가 트랜잭션 시작 시각이라 갓 넣은 행의 나이가 0 근처가 되므로, DB 시계 기준으로 직접 민다. */
  private void insert(int ageSeconds, String status) {
    entityManager
        .createNativeQuery(
            "INSERT INTO push_deliveries "
                + "(outbox_event_id, installation_id, target_user_id, status, attempt_count, "
                + "next_attempt_at, created_at, updated_at) "
                + "VALUES (1, :installationId, :userId, :status, 0, NOW(), "
                + "NOW() - make_interval(secs => :age), NOW())")
        .setParameter("installationId", UUID.randomUUID())
        .setParameter("userId", UUID.randomUUID())
        .setParameter("status", status)
        .setParameter("age", ageSeconds)
        .executeUpdate();
  }
}
