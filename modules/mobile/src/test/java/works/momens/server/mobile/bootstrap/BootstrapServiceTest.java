package works.momens.server.mobile.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import works.momens.server.mobile.bootstrap.BootstrapContext.AccessibleProject;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.core.ProjectSnapshot;
import works.momens.server.user.AvatarPreference;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;
import works.momens.server.workspace.membership.UserWorkspaceMembership;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;

/**
 * bootstrap 응답의 구성 정책을 검증합니다. 검증 범위는 기본 프로젝트 선정, 워크스페이스 역할 매핑, 프로젝트가 없는 경우의 응답 정책, 워크스페이스 소속 여부로
 * 한정하며, 각 도메인 모듈의 동작은 해당 모듈의 테스트에서 검증합니다.
 */
@ExtendWith(MockitoExtension.class)
class BootstrapServiceTest {

  @Mock private UserService userService;
  @Mock private ProjectReader projectReader;
  @Mock private WorkspaceMembershipReader workspaceMembershipReader;
  @InjectMocks private BootstrapService bootstrapService;

  private static final UUID USER_ID = UUID.randomUUID();

  @Test
  @DisplayName("가장 최근 project를 기본으로 고르고 각 project에 workspace role을 매핑한다")
  void loadPicksNewestProjectAsDefaultAndMapsWorkspaceRoles() {
    UUID ownedWorkspace = UUID.randomUUID();
    UUID joinedWorkspace = UUID.randomUUID();
    UUID newer = UUID.randomUUID();
    UUID older = UUID.randomUUID();
    when(userService.getProfile(USER_ID)).thenReturn(profile());
    when(workspaceMembershipReader.listUserMemberships(USER_ID))
        .thenReturn(
            List.of(
                new UserWorkspaceMembership(ownedWorkspace, "owner"),
                new UserWorkspaceMembership(joinedWorkspace, "member")));
    // 멤버십 스냅샷의 workspace id로 project를 조회한다. listByWorkspaceIds는 생성 최신순 정렬을
    // 보장하고(MOM-59), 조합 서비스는 그 순서를 그대로 신뢰한다.
    when(projectReader.listByWorkspaceIds(Set.of(ownedWorkspace, joinedWorkspace)))
        .thenReturn(
            List.of(
                snapshot(newer, joinedWorkspace, "newer"),
                snapshot(older, ownedWorkspace, "older")));

    BootstrapContext context = bootstrapService.load(USER_ID);

    assertThat(context.me().id()).isEqualTo(USER_ID);
    assertThat(context.defaultProjectId()).isEqualTo(newer);
    assertThat(context.projects())
        .containsExactly(
            new AccessibleProject(newer, "newer", "member"),
            new AccessibleProject(older, "older", "owner"));
  }

  @Test
  @DisplayName("워크스페이스에 소속되지 않은 사용자의 소속 여부는 false, 기본 프로젝트는 null, 프로젝트 목록은 빈 목록으로 반환한다")
  void loadReturnsNullDefaultAndEmptyProjectsForUserWithoutProjects() {
    when(userService.getProfile(USER_ID)).thenReturn(profile());
    when(workspaceMembershipReader.listUserMemberships(USER_ID)).thenReturn(List.of());
    when(projectReader.listByWorkspaceIds(Set.of())).thenReturn(List.of());

    BootstrapContext context = bootstrapService.load(USER_ID);

    assertThat(context.hasWorkspace()).isFalse();
    assertThat(context.defaultProjectId()).isNull();
    assertThat(context.projects()).isEmpty();
  }

  @Test
  @DisplayName("접근할 수 있는 프로젝트가 없어도 워크스페이스에 소속된 사용자로 판단한다")
  void loadReportsWorkspaceMembershipForMemberWithoutProjects() {
    UUID workspaceId = UUID.randomUUID();
    when(userService.getProfile(USER_ID)).thenReturn(profile());
    when(workspaceMembershipReader.listUserMemberships(USER_ID))
        .thenReturn(List.of(new UserWorkspaceMembership(workspaceId, "member")));
    when(projectReader.listByWorkspaceIds(Set.of(workspaceId))).thenReturn(List.of());

    BootstrapContext context = bootstrapService.load(USER_ID);

    assertThat(context.hasWorkspace()).isTrue();
  }

  private static UserProfile profile() {
    return new UserProfile(
        USER_ID,
        "minji@momens.works",
        "김민지",
        null,
        null,
        AvatarPreference.PHOTO,
        Instant.now(),
        Instant.now(),
        false);
  }

  private static ProjectSnapshot snapshot(UUID id, UUID workspaceId, String name) {
    return new ProjectSnapshot(id, workspaceId, name, null, null);
  }
}
