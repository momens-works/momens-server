package works.momens.server.signal.action;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SignalActionRepository extends JpaRepository<SignalAction, UUID> {

  @Query("SELECT a FROM SignalAction a WHERE a.signalId = :signalId AND a.restoredAt IS NULL")
  Optional<SignalAction> findBySignalId(@Param("signalId") UUID signalId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<SignalAction> findByIdAndSignalId(UUID id, UUID signalId);
}
