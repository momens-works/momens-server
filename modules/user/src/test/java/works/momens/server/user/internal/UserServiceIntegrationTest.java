package works.momens.server.user.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.transaction.TestTransaction;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.AvatarPreference;
import works.momens.server.user.UserErrorCode;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, UserServiceImpl.class})
class UserServiceIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private UserService userService;
  @Autowired private UserRepository userRepository;
  @Autowired private EntityManager entityManager;

  @Test
  @DisplayName("없는 이메일이면 새 사용자를 만들어 프로필을 반환한다")
  void findOrCreateCreatesNewUser() {
    UserProfile created = userService.findOrCreate("new@momens.works", "홍길동", "https://a/x.png");

    assertThat(created.id()).isNotNull();
    assertThat(created.email()).isEqualTo("new@momens.works");
    assertThat(created.name()).isEqualTo("홍길동");
    assertThat(created.storedAvatarUrl()).isEqualTo("https://a/x.png");
    assertThat(created.jobRole()).isNull();
  }

  @Test
  @DisplayName("기존 사용자를 조회하면 이름을 유지하고 프로필 이미지를 갱신한다")
  void findOrCreateReusesExistingUserAndPreservesName() {
    UserProfile first = userService.findOrCreate("same@momens.works", "이전", null);

    // 로그인 요청마다 별도의 트랜잭션을 사용합니다.
    // 첫 번째 호출을 커밋한 뒤 새 트랜잭션에서 다시 호출해 테스트 트랜잭션의 1차 캐시가 아닌
    // 데이터베이스에 저장된 행을 기준으로 동작하는지 검증합니다.
    TestTransaction.flagForCommit();
    TestTransaction.end();
    TestTransaction.start();

    UserProfile second = userService.findOrCreate("same@momens.works", "변경", "https://a/y.png");

    assertThat(second.id()).isEqualTo(first.id());
    assertThat(second.name()).isEqualTo("이전");
    assertThat(second.storedAvatarUrl()).isEqualTo("https://a/y.png");

    userRepository.deleteById(second.id());
    TestTransaction.flagForCommit();
    TestTransaction.end();
    TestTransaction.start();
  }

  @Test
  @DisplayName("프로필 수정은 전달한 필드만 바꾼다")
  void updateProfileChangesProvidedFieldsOnly() {
    UUID id = userService.findOrCreate("edit@momens.works", "원래", null).id();

    UserProfile updated = userService.updateProfile(id, "새이름", "Engineer", null);
    assertThat(updated.name()).isEqualTo("새이름");
    assertThat(updated.jobRole()).isEqualTo("Engineer");

    UserProfile nameKept = userService.updateProfile(id, null, "Designer", null);
    assertThat(nameKept.name()).isEqualTo("새이름");
    assertThat(nameKept.jobRole()).isEqualTo("Designer");
  }

  @Test
  @DisplayName("이니셜을 고른 값은 다른 필드를 수정하거나 다시 로그인해도 유지된다")
  void avatarPreferenceIsKeptAcrossUpdatesAndLogin() {
    UserProfile created =
        userService.findOrCreate("avatar@momens.works", "홍길동", "https://a/old.png");
    assertThat(created.avatarPreference()).isEqualTo(AvatarPreference.PHOTO);
    assertThat(created.visibleAvatarUrl()).isEqualTo("https://a/old.png");

    userService.updateProfile(created.id(), null, null, AvatarPreference.INITIALS);
    userService.updateProfile(created.id(), "김철수", null, null);
    userService.findOrCreate("avatar@momens.works", "홍길동", "https://a/new.png");
    entityManager.flush();
    entityManager.clear();

    UserProfile reloaded = userService.getProfile(created.id());
    assertThat(reloaded.avatarPreference()).isEqualTo(AvatarPreference.INITIALS);
    assertThat(reloaded.storedAvatarUrl()).isEqualTo("https://a/new.png");
    assertThat(reloaded.visibleAvatarUrl()).isNull();
  }

  @Test
  @DisplayName("여러 프로필 조회는 존재하는 사용자만 반환한다")
  void getProfilesReturnsOnlyExistingUsers() {
    UUID kim = userService.findOrCreate("kim@momens.works", "김민지", "https://a/kim.png").id();
    UUID lee = userService.findOrCreate("lee@momens.works", "이서준", null).id();

    List<UserProfile> profiles = userService.getProfiles(List.of(kim, lee, UUID.randomUUID()));

    // 없는 id는 에러 없이 빠진다(반환 크기는 입력 이하, CrudRepository.findAllById 계약).
    assertThat(profiles)
        .extracting(UserProfile::id, UserProfile::name)
        .containsExactlyInAnyOrder(tuple(kim, "김민지"), tuple(lee, "이서준"));
  }

  @Test
  @DisplayName("같은 이메일의 사용자가 여러 명이면 이메일 조회는 한 명을 고르지 않고 거부한다")
  void findByEmailRejectsAmbiguousEmail() {
    userRepository.save(User.builder().email("dup@momens.works").name("홍길동").build());
    userRepository.save(User.builder().email("dup@momens.works").name("김철수").build());

    assertThatThrownBy(() -> userService.findByEmail("dup@momens.works"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(UserErrorCode.USER_EMAIL_AMBIGUOUS);
    assertThatThrownBy(() -> userService.findOrCreate("dup@momens.works", "이영희", null))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(UserErrorCode.USER_EMAIL_AMBIGUOUS);
  }

  @Test
  @DisplayName("없는 사용자의 프로필을 조회하면 USER_NOT_FOUND로 거부한다")
  void getProfileThrowsWhenMissing() {
    assertThatThrownBy(() -> userService.getProfile(UUID.randomUUID()))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(UserErrorCode.USER_NOT_FOUND);
  }
}
