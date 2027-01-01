package works.momens.server.user.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.IdentityProvider;
import works.momens.server.user.UserDeleter;
import works.momens.server.user.UserErrorCode;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

/** 삭제와 이후 요청을 서로 다른 트랜잭션에서 실행합니다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, UserServiceImpl.class, UserDeleterImpl.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class UserDeleterIntegrationTest extends AbstractPostgresIntegrationTest {

  private static final String EMAIL = "delete-user@momens.works";

  @Autowired private UserDeleter userDeleter;
  @Autowired private UserService userService;
  @Autowired private PlatformTransactionManager transactionManager;
  @Autowired private JdbcTemplate jdbcTemplate;

  @AfterEach
  void deleteUsers() {
    jdbcTemplate.update("DELETE FROM users");
  }

  @Test
  @DisplayName("사용자를 삭제하면 행은 남고 개인정보와 로그인 수단은 지워진다")
  void erasesPersonalDataAndIdentities() {
    UUID userId = login("sub-erase").id();
    userService.updateProfile(userId, null, "Engineer", null);
    userService.completeMobileOnboarding(userId);

    delete(userId);

    UserProfile deleted = userService.getProfile(userId);
    assertThat(deleted.deleted()).isTrue();
    assertThat(deleted.email()).isNull();
    assertThat(deleted.name()).isNull();
    assertThat(deleted.jobRole()).isNull();
    assertThat(deleted.storedAvatarUrl()).isNull();
    assertThat(userService.isMobileOnboardingCompleted(userId)).isFalse();
    assertThat(userService.findByEmail(EMAIL)).isEmpty();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM user_identities WHERE user_id = ?", Long.class, userId))
        .isZero();
  }

  @Test
  @DisplayName("삭제한 뒤 같은 로그인 수단으로 로그인하면 새 사용자를 만든다")
  void createsNewUserOnLoginAfterDeletion() {
    UUID deletedId = login("sub-rejoin").id();
    delete(deletedId);

    UserProfile rejoined = login("sub-rejoin");

    assertThat(rejoined.id()).isNotEqualTo(deletedId);
    assertThat(rejoined.deleted()).isFalse();
    assertThat(userService.getProfile(deletedId).name()).isNull();
  }

  @Test
  @DisplayName("이메일 없이 조회하면 삭제한 사용자가 여러 명이어도 아무도 반환하지 않는다")
  void findByEmailIgnoresDeletedUsers() {
    delete(login("sub-null-email-1").id());
    delete(login("sub-null-email-2").id());

    assertThat(userService.findByEmail(null)).isEmpty();
  }

  @Test
  @DisplayName("이미 삭제한 사용자는 다시 삭제하거나 수정할 수 없다")
  void rejectsChangesToDeletedUser() {
    UUID userId = login("sub-twice").id();
    delete(userId);

    assertThatThrownBy(() -> delete(userId))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(CommonErrorCode.AUTH_ACCOUNT_DELETED);
    assertUserNotFound(() -> userService.updateProfile(userId, "홍길동", null, null));
    assertUserNotFound(() -> userService.completeMobileOnboarding(userId));
  }

  @Test
  @DisplayName("삭제하는 동안 들어온 프로필 수정은 삭제가 끝나기를 기다린 뒤 거부된다")
  void concurrentProfileUpdateDoesNotRestorePersonalData() throws Exception {
    UUID userId = login("sub-race").id();
    CountDownLatch deleted = new CountDownLatch(1);
    CountDownLatch commit = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<?> deletion =
          executor.submit(() ->
              new TransactionTemplate(transactionManager)
                  .executeWithoutResult(status -> {
                    userDeleter.delete(userId);
                    status.flush();
                    deleted.countDown();
                    await(commit);
                  }));
      await(deleted);
      Future<?> update =
          executor.submit(() -> userService.updateProfile(userId, "홍길동", null, null));
      awaitLockWait();
      commit.countDown();

      deletion.get(10, TimeUnit.SECONDS);
      assertThatThrownBy(() -> update.get(10, TimeUnit.SECONDS))
          .hasCauseInstanceOf(BusinessException.class);
      assertThat(userService.getProfile(userId).name()).isNull();
    } finally {
      commit.countDown();
      executor.shutdownNow();
    }
  }

  @Test
  @DisplayName("트랜잭션 없이 삭제를 호출하면 거부한다")
  void requiresCallerTransaction() {
    UUID userId = login("sub-mandatory").id();

    assertThatThrownBy(() -> userDeleter.delete(userId))
        .isInstanceOf(IllegalTransactionStateException.class);
  }

  @Test
  @DisplayName("이름과 이메일은 삭제한 사용자만 비울 수 있고 삭제한 사용자에게는 개인정보를 저장할 수 없다")
  void constraintTiesPersonalDataToDeletion() {
    UUID activeId = login("sub-active").id();
    UUID deletedId = login("sub-deleted").id();
    delete(deletedId);

    for (String column : List.of("email", "name")) {
      assertThatThrownBy(() ->
              jdbcTemplate.update("UPDATE users SET " + column + " = NULL WHERE id = ?", activeId))
          .isInstanceOf(DataIntegrityViolationException.class);
    }
    for (String column : List.of("email", "name", "avatar_url", "job_role")) {
      assertThatThrownBy(() ->
              jdbcTemplate.update("UPDATE users SET " + column + " = 'x' WHERE id = ?", deletedId))
          .isInstanceOf(DataIntegrityViolationException.class);
    }
  }

  private UserProfile login(String providerUserId) {
    return userService.findOrCreateByIdentity(
        IdentityProvider.GOOGLE, providerUserId, EMAIL, "홍길동", "https://a/x.png");
  }

  private void delete(UUID userId) {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(status -> userDeleter.delete(userId));
  }

  private static void assertUserNotFound(ThrowingCallable callable) {
    assertThatThrownBy(callable)
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(UserErrorCode.USER_NOT_FOUND);
  }

  private void awaitLockWait() throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (System.nanoTime() < deadline) {
      Long waiting =
          jdbcTemplate.queryForObject(
              "SELECT count(*) FROM pg_stat_activity"
                  + " WHERE datname = current_database() AND wait_event_type = 'Lock'",
              Long.class);
      if (waiting != null && waiting > 0) {
        return;
      }
      Thread.sleep(20);
    }
    throw new AssertionError("profile update did not wait for the deletion");
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
