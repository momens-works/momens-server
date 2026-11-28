package works.momens.server.workspace.membership.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import works.momens.server.common.persistence.JpaAuditingConfig;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.workspace.WorkspaceSeedSql;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
class WorkspaceMemberRepositoryIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private WorkspaceMemberRepository workspaceMemberRepository;
  @Autowired private TestEntityManager entityManager;

  @Test
  @DisplayName("워크스페이스 멤버를 복합 키로 저장하고 감사 시각을 채운다")
  void savesWorkspaceMemberWithCompositeKeyAndAuditFields() {
    UUID workspaceId = WorkspaceSeedSql.insertWorkspace(entityManager, "momens-ops");
    UUID userId = WorkspaceSeedSql.insertUser(entityManager, "owner@momens.works");

    workspaceMemberRepository.save(
        WorkspaceMember.builder().workspaceId(workspaceId).userId(userId).role("owner").build());
    entityManager.flush();
    entityManager.clear();

    WorkspaceMember found =
        workspaceMemberRepository
            .findById(new WorkspaceMemberId(workspaceId, userId))
            .orElseThrow();

    assertThat(found.getRole()).isEqualTo("owner");
    assertThat(found.getCreatedAt()).isNotNull();
    assertThat(found.getUpdatedAt()).isNotNull();
    assertThat(workspaceMemberRepository.findByWorkspaceIdOrderByCreatedAtAscUserIdAsc(workspaceId))
        .hasSize(1);
  }
}
