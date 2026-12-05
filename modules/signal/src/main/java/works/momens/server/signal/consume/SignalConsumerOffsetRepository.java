package works.momens.server.signal.consume;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SignalConsumerOffsetRepository extends JpaRepository<SignalConsumerOffset, String> {

  /** 여러 인스턴스가 동일한 consumer의 이벤트를 동시에 처리하지 않도록 보장합니다. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from SignalConsumerOffset o where o.consumerName = :consumerName")
  Optional<SignalConsumerOffset> lockByName(@Param("consumerName") String consumerName);

  /** 소비 위치를 초기화합니다. 이미 초기화된 소비 위치는 변경하지 않습니다. */
  @Modifying
  @Query(
      value =
          "INSERT INTO signal_consumer_offsets (consumer_name, last_outbox_id, created_at, updated_at) "
              + "VALUES (:consumerName, :lastOutboxId, NOW(), NOW()) "
              + "ON CONFLICT (consumer_name) DO NOTHING",
      nativeQuery = true)
  void seedIgnoringConflict(
      @Param("consumerName") String consumerName, @Param("lastOutboxId") long lastOutboxId);
}
