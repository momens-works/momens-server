package works.momens.server.user.internal;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.user.UserDeleter;
import works.momens.server.user.UserErrorCode;

@Service
@RequiredArgsConstructor
class UserDeleterImpl implements UserDeleter {

  private final UserRepository userRepository;
  private final UserIdentityRepository userIdentityRepository;
  private final Clock clock = Clock.systemUTC();

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void lock(UUID userId) {
    getForUpdate(userId);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void delete(UUID userId) {
    getForUpdate(userId).delete(clock.instant());
    userIdentityRepository.deleteByUserId(userId);
  }

  private User getForUpdate(UUID userId) {
    return userRepository
        .findByIdAndDeletedAtIsNull(userId)
        .orElseThrow(() ->
            new BusinessException(
                UserErrorCode.USER_NOT_FOUND, Map.of("user_id", userId.toString())));
  }
}
