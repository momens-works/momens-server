package works.momens.server.user.internal;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface UserRepository extends JpaRepository<User, UUID> {

  /** 같은 이메일의 사용자가 여럿인지 판별할 수 있도록 최대 두 건만 조회합니다. */
  List<User> findTop2ByEmailAndDeletedAtIsNull(String email);

  boolean existsByIdAndDeletedAtIsNotNull(UUID id);

  /** 탈퇴와 프로필 변경이 겹쳐 지운 개인정보가 다시 저장되지 않도록 행을 잠그고 조회합니다. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<User> findByIdAndDeletedAtIsNull(UUID id);

  @Query(
      value = "SELECT id FROM users WHERE id = :id AND deleted_at IS NULL FOR SHARE",
      nativeQuery = true)
  Optional<UUID> lockActiveForShare(@Param("id") UUID id);
}
