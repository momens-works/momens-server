package works.momens.server.user.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
class UserRepositoryIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private UserRepository userRepository;
  @Autowired private TestEntityManager entityManager;

  @Test
  @DisplayName("사용자를 저장하면 UUID v4 id와 감사 시각을 채운다")
  void savesUserWithGeneratedIdAndAuditFields() {
    User saved = userRepository.save(User.builder().email("a@momens.works").name("홍길동").build());

    assertThat(saved.getId()).isNotNull();
    assertThat(saved.getId().version()).as("UUID v4 PK").isEqualTo(4);
    assertThat(saved.getCreatedAt()).isNotNull();
    assertThat(saved.getUpdatedAt()).isNotNull();
  }

  @Test
  @DisplayName("사용자를 저장하고 영속성 컨텍스트를 비운 뒤 조회하면 이메일, 이름, 생성 시각을 그대로 읽는다")
  void readsBackPersistedUser() {
    User saved = userRepository.save(User.builder().email("b@momens.works").name("이름").build());
    entityManager.flush();
    entityManager.clear();

    User found = userRepository.findById(saved.getId()).orElseThrow();

    assertThat(found.getEmail()).isEqualTo("b@momens.works");
    assertThat(found.getName()).isEqualTo("이름");
    assertThat(found.getCreatedAt()).isNotNull();
  }
}
