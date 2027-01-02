package works.momens.server.web.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import works.momens.server.auth.AccessTokenTestFactory;
import works.momens.server.common.test.AbstractPostgresIntegrationTest;
import works.momens.server.user.IdentityProvider;
import works.momens.server.user.UserProfile;
import works.momens.server.user.UserService;

/**
 * 워크스페이스 멤버 관련 endpoint를 애플리케이션 실행 환경에서 검증하는 통합 테스트입니다(MOM-0864).
 *
 * <p>실제 토큰과 PostgreSQL을 사용해 보안 필터 체인부터 응답 형식, 정렬 순서, 요청자의 역할에 따른 응답, 에러 코드까지 전체 흐름을 검증합니다. 사용자는
 * user 모듈의 public API로 생성하고, 워크스페이스와 멤버십은 생성 endpoint가 아직 없으므로 SQL로 직접 저장합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WebWorkspaceMembersIntegrationTest extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenTestFactory accessTokens;
  @Autowired private UserService userService;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("멤버 목록을 가입 시각 오름차순으로 응답한다")
  void listReturnsMembersSortedByJoinedAt() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-sorted");
    UserProfile caller = user("members-sorted-caller@momens.works", "나중에 오는 이름");
    UserProfile joinedSecond = user("members-sorted-second@momens.works", "다음에 오는 이름");
    UserProfile joinedLast = user("members-sorted-third@momens.works", "가장 먼저 오는 이름");
    addMember(workspaceId, caller.id(), "owner", Instant.parse("2026-08-01T00:00:00Z"));
    addMember(workspaceId, joinedSecond.id(), "admin", Instant.parse("2026-08-05T00:00:00Z"));
    addMember(workspaceId, joinedLast.id(), "member", Instant.parse("2026-08-10T00:00:00Z"));

    mockMvc
        .perform(authorized(get("/api/workspaces/{id}/members", workspaceId), caller.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.members.length()").value(3))
        .andExpect(jsonPath("$.members[0].id").value(caller.id().toString()))
        .andExpect(jsonPath("$.members[0].email").value("members-sorted-caller@momens.works"))
        .andExpect(jsonPath("$.members[0].role").value("owner"))
        .andExpect(jsonPath("$.members[0].created_at").exists())
        .andExpect(jsonPath("$.members[0].updated_at").exists())
        .andExpect(jsonPath("$.members[1].id").value(joinedSecond.id().toString()))
        .andExpect(jsonPath("$.members[2].id").value(joinedLast.id().toString()));
  }

  @Test
  @DisplayName("이니셜을 고른 멤버의 사진은 팀원의 멤버 목록과 snapshot에서 빠지고 고르지 않은 멤버의 사진은 남는다")
  void avatarUrlFollowsMemberPreference() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-avatar");
    UserProfile photo =
        userService.findOrCreate("members-avatar-photo@momens.works", "홍길동", "https://a/photo.png");
    UserProfile initials =
        userService.findOrCreate(
            "members-avatar-initials@momens.works", "김철수", "https://a/initials.png");
    addMember(workspaceId, photo.id(), "owner", Instant.parse("2026-08-01T00:00:00Z"));
    addMember(workspaceId, initials.id(), "member", Instant.parse("2026-08-05T00:00:00Z"));

    mockMvc
        .perform(
            authorized(patch("/api/me"), initials.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"avatar_preference\":\"initials\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.avatar_url").value("https://a/initials.png"))
        .andExpect(jsonPath("$.user.avatar_preference").value("initials"));

    for (String path : List.of("members", "snapshot")) {
      mockMvc
          .perform(authorized(get("/api/workspaces/{id}/" + path, workspaceId), photo.id()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.members[0].avatar_url").value("https://a/photo.png"))
          .andExpect(jsonPath("$.members[1].id").value(initials.id().toString()))
          .andExpect(jsonPath("$.members[1].avatar_url").doesNotExist());
    }
  }

  @Test
  @DisplayName("멤버가 아닌 요청자는 멤버 목록을 조회할 수 없다")
  void listRejectsCallerWhoIsNotMember() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-stranger");
    UserProfile stranger = user("members-stranger@momens.works", "비멤버");
    addMember(workspaceId, user("members-owner@momens.works", "소유자").id(), "owner");

    mockMvc
        .perform(authorized(get("/api/workspaces/{id}/members", workspaceId), stranger.id()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("AUTH_FORBIDDEN"))
        .andExpect(jsonPath("$.error.details.workspace_id").value(workspaceId.toString()))
        .andExpect(jsonPath("$.error.details.required_role").value("member"));
  }

  @Test
  @DisplayName("워크스페이스가 없으면 멤버 목록 조회에 404로 응답한다")
  void listReturnsNotFoundForMissingWorkspace() throws Exception {
    UserProfile caller = user("members-missing-ws@momens.works", "요청자");

    mockMvc
        .perform(authorized(get("/api/workspaces/{id}/members", UUID.randomUUID()), caller.id()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_NOT_FOUND"));
  }

  @Test
  @DisplayName("역할 변경을 저장하고 updated 메시지로 응답한다")
  void updateChangesRoleAndReturnsUpdatedMessage() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-promote");
    UserProfile admin = user("members-promote-admin@momens.works", "관리자");
    UserProfile target = user("members-promote-target@momens.works", "대상자");
    addMember(workspaceId, admin.id(), "admin");
    addMember(workspaceId, target.id(), "member");

    mockMvc
        .perform(
            authorized(
                    patch("/api/workspaces/{id}/members/{userId}", workspaceId, target.id()),
                    admin.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"admin\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("updated"));

    assertThat(readRole(workspaceId, target.id())).isEqualTo("admin");
  }

  @Test
  @DisplayName("요청자의 역할이 member이면 403과 필요한 최소 역할을 함께 응답한다")
  void updateRejectsCallerWithMemberRole() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-promote-denied");
    UserProfile caller = user("members-promote-denied@momens.works", "일반 멤버");
    UserProfile target = user("members-promote-denied-target@momens.works", "대상자");
    addMember(workspaceId, caller.id(), "member");
    addMember(workspaceId, target.id(), "member");

    mockMvc
        .perform(
            authorized(
                    patch("/api/workspaces/{id}/members/{userId}", workspaceId, target.id()),
                    caller.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"admin\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("AUTH_FORBIDDEN"))
        .andExpect(jsonPath("$.error.details.required_role").value("admin"));
  }

  @Test
  @DisplayName("대상이 owner이면 역할 변경을 409로 거부한다")
  void updateRejectsOwnerTarget() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-owner-protected");
    UserProfile admin = user("members-owner-protected-admin@momens.works", "관리자");
    UserProfile owner = user("members-owner-protected-owner@momens.works", "소유자");
    addMember(workspaceId, admin.id(), "admin");
    addMember(workspaceId, owner.id(), "owner");

    mockMvc
        .perform(
            authorized(
                    patch("/api/workspaces/{id}/members/{userId}", workspaceId, owner.id()),
                    admin.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"member\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_OWNER_PROTECTED"));
  }

  @Test
  @DisplayName("owner를 부여하려는 요청은 400으로 응답한다")
  void updateRejectsOwnerRoleValue() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-invalid-role");
    UserProfile admin = user("members-invalid-role-admin@momens.works", "관리자");
    UserProfile target = user("members-invalid-role-target@momens.works", "대상자");
    addMember(workspaceId, admin.id(), "admin");
    addMember(workspaceId, target.id(), "member");

    mockMvc
        .perform(
            authorized(
                    patch("/api/workspaces/{id}/members/{userId}", workspaceId, target.id()),
                    admin.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"owner\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.details.fields[0].field").value("role"));
  }

  @Test
  @DisplayName("대상이 멤버가 아니면 404로 응답한다")
  void updateReturnsNotFoundWhenTargetIsNotMember() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-target-missing");
    UserProfile admin = user("members-target-missing-admin@momens.works", "관리자");
    UserProfile stranger = user("members-target-missing-stranger@momens.works", "비멤버");
    addMember(workspaceId, admin.id(), "admin");

    mockMvc
        .perform(
            authorized(
                    patch("/api/workspaces/{id}/members/{userId}", workspaceId, stranger.id()),
                    admin.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"admin\"}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_MEMBER_NOT_FOUND"));
  }

  @Test
  @DisplayName("owner가 admin에게 소유권을 이전하면 owner는 한 명만 남고 기존 owner는 admin이 된다")
  void transferOwnershipSwapsOwnerAndAdmin() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-transfer");
    UserProfile owner = user("members-transfer-owner@momens.works", "소유자");
    UserProfile target = user("members-transfer-target@momens.works", "대상자");
    UserProfile bystander = user("members-transfer-bystander@momens.works", "다른 관리자");
    addMember(workspaceId, owner.id(), "owner");
    addMember(workspaceId, target.id(), "admin");
    addMember(workspaceId, bystander.id(), "admin");

    transferOwnership(workspaceId, owner.id(), target.id())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("transferred"));

    assertThat(readRole(workspaceId, target.id())).isEqualTo("owner");
    assertThat(readRole(workspaceId, owner.id())).isEqualTo("admin");
    assertThat(readRole(workspaceId, bystander.id())).isEqualTo("admin");
  }

  @Test
  @DisplayName("요청자가 owner가 아니면 소유권 이전을 403으로 거부하고 필요한 역할을 응답한다")
  void transferOwnershipRejectsCallerWhoIsNotOwner() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-transfer-denied");
    UserProfile owner = user("members-transfer-denied-owner@momens.works", "소유자");
    UserProfile admin = user("members-transfer-denied-admin@momens.works", "관리자");
    addMember(workspaceId, owner.id(), "owner");
    addMember(workspaceId, admin.id(), "admin");

    transferOwnership(workspaceId, admin.id(), admin.id())
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("AUTH_FORBIDDEN"))
        .andExpect(jsonPath("$.error.details.required_role").value("owner"));

    assertThat(readRole(workspaceId, owner.id())).isEqualTo("owner");
    assertThat(readRole(workspaceId, admin.id())).isEqualTo("admin");
  }

  @Test
  @DisplayName("대상의 역할이 member이거나 owner 자신이면 소유권 이전을 409로 거부하고 역할을 유지한다")
  void transferOwnershipRejectsTargetWhoIsNotAdmin() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-transfer-not-admin");
    UserProfile owner = user("members-transfer-not-admin-owner@momens.works", "소유자");
    UserProfile member = user("members-transfer-not-admin-member@momens.works", "일반 멤버");
    addMember(workspaceId, owner.id(), "owner");
    addMember(workspaceId, member.id(), "member");

    for (UUID targetId : List.of(member.id(), owner.id())) {
      transferOwnership(workspaceId, owner.id(), targetId)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.error.code").value("WORKSPACE_OWNERSHIP_TARGET_NOT_ADMIN"));
    }

    assertThat(readRole(workspaceId, owner.id())).isEqualTo("owner");
    assertThat(readRole(workspaceId, member.id())).isEqualTo("member");
  }

  @Test
  @DisplayName("대상이 멤버가 아니면 소유권 이전에 404로 응답하고 owner를 유지한다")
  void transferOwnershipReturnsNotFoundWhenTargetIsNotMember() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-transfer-absent");
    UserProfile owner = user("members-transfer-absent-owner@momens.works", "소유자");
    UserProfile stranger = user("members-transfer-absent-stranger@momens.works", "비멤버");
    addMember(workspaceId, owner.id(), "owner");

    transferOwnership(workspaceId, owner.id(), stranger.id())
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_MEMBER_NOT_FOUND"));

    assertThat(readRole(workspaceId, owner.id())).isEqualTo("owner");
  }

  @Test
  @DisplayName("멤버 제거를 저장하고 removed 메시지로 응답한다")
  void removeDeletesMemberAndReturnsRemovedMessage() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-remove");
    UserProfile admin = user("members-remove-admin@momens.works", "관리자");
    UserProfile target = user("members-remove-target@momens.works", "대상자");
    addMember(workspaceId, admin.id(), "admin");
    addMember(workspaceId, target.id(), "member");

    mockMvc
        .perform(
            authorized(
                delete("/api/workspaces/{id}/members/{userId}", workspaceId, target.id()),
                admin.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("removed"));

    assertThat(readRoles(workspaceId)).containsExactly("admin");
  }

  @Test
  @DisplayName("멤버를 제거하면 그 멤버에게 보낸 대기 중인 초대만 제거한 사람의 이름으로 폐기한다")
  void removeRevokesPendingInvitationsOfRemovedMember() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-remove-invites");
    UUID otherWorkspaceId = insertWorkspace("web-members-remove-invites-other");
    UserProfile admin = user("members-remove-invites-admin@momens.works", "관리자");
    UserProfile target = user("members-remove-invites-target@momens.works", "대상자");
    addMember(workspaceId, admin.id(), "admin");
    addMember(workspaceId, target.id(), "member");
    UUID targetInvitation = insertPendingInvitation(workspaceId, target.email());
    UUID otherEmailInvitation =
        insertPendingInvitation(workspaceId, "members-remove-invites-other@momens.works");
    UUID otherWorkspaceInvitation = insertPendingInvitation(otherWorkspaceId, target.email());

    mockMvc
        .perform(
            authorized(
                delete("/api/workspaces/{id}/members/{userId}", workspaceId, target.id()),
                admin.id()))
        .andExpect(status().isOk());

    assertThat(readInvitation(targetInvitation))
        .containsEntry("status", "revoked")
        .containsEntry("revoked_by_user_id", admin.id());
    assertThat(readInvitation(otherEmailInvitation)).containsEntry("status", "pending");
    assertThat(readInvitation(otherWorkspaceInvitation)).containsEntry("status", "pending");
  }

  @Test
  @DisplayName("멤버 제거가 거부되면 대상에게 보낸 대기 중인 초대를 폐기하지 않는다")
  void rejectedRemovalKeepsPendingInvitations() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-remove-invites-rejected");
    UserProfile admin = user("members-remove-invites-rejected-admin@momens.works", "관리자");
    UserProfile owner = user("members-remove-invites-rejected-owner@momens.works", "소유자");
    addMember(workspaceId, admin.id(), "admin");
    addMember(workspaceId, owner.id(), "owner");
    UUID invitation = insertPendingInvitation(workspaceId, owner.email());

    mockMvc
        .perform(
            authorized(
                delete("/api/workspaces/{id}/members/{userId}", workspaceId, owner.id()),
                admin.id()))
        .andExpect(status().isConflict());

    assertThat(readInvitation(invitation)).containsEntry("status", "pending");
  }

  @Test
  @DisplayName("자기 자신을 제거하려는 요청은 409로 응답한다")
  void removeRejectsSelf() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-remove-self");
    UserProfile admin = user("members-remove-self@momens.works", "관리자");
    addMember(workspaceId, admin.id(), "admin");

    mockMvc
        .perform(
            authorized(
                delete("/api/workspaces/{id}/members/{userId}", workspaceId, admin.id()),
                admin.id()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_SELF_REMOVAL_NOT_ALLOWED"));
  }

  @Test
  @DisplayName("대상이 owner이면 멤버 제거를 409로 거부한다")
  void removeRejectsOwnerTarget() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-remove-owner");
    UserProfile admin = user("members-remove-owner-admin@momens.works", "관리자");
    UserProfile owner = user("members-remove-owner-owner@momens.works", "소유자");
    addMember(workspaceId, admin.id(), "admin");
    addMember(workspaceId, owner.id(), "owner");

    mockMvc
        .perform(
            authorized(
                delete("/api/workspaces/{id}/members/{userId}", workspaceId, owner.id()),
                admin.id()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_OWNER_PROTECTED"));
  }

  @Test
  @DisplayName("워크스페이스가 없으면 멤버 제거에 404로 응답한다")
  void removeReturnsNotFoundForMissingWorkspace() throws Exception {
    UserProfile caller = user("members-remove-missing-ws@momens.works", "요청자");

    mockMvc
        .perform(
            authorized(
                delete(
                    "/api/workspaces/{id}/members/{userId}", UUID.randomUUID(), UUID.randomUUID()),
                caller.id()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_NOT_FOUND"));
  }

  @Test
  @DisplayName("멤버가 나가면 left 메시지로 응답하고 이후에는 워크스페이스에 접근할 수 없다")
  void leaveDeletesOwnMembershipAndBlocksAccess() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-leave");
    UserProfile owner = user("members-leave-owner@momens.works", "소유자");
    UserProfile member = user("members-leave-member@momens.works", "나가는 사람");
    addMember(workspaceId, owner.id(), "owner");
    addMember(workspaceId, member.id(), "member");

    mockMvc
        .perform(authorized(delete("/api/workspaces/{id}/members/me", workspaceId), member.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("left"));

    assertThat(readRoles(workspaceId)).containsExactly("owner");
    mockMvc
        .perform(authorized(get("/api/workspaces/{id}/members", workspaceId), member.id()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("AUTH_FORBIDDEN"));
  }

  @Test
  @DisplayName("멤버가 나가면 그 멤버에게 보낸 대기 중인 초대를 폐기해 그 초대로 다시 들어올 수 없다")
  void leaveRevokesPendingInvitationSoItCannotBeAccepted() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-leave-invites");
    UserProfile owner = user("members-leave-invites-owner@momens.works", "소유자");
    UserProfile member = user("members-leave-invites-member@momens.works", "나가는 사람");
    addMember(workspaceId, owner.id(), "owner");
    addMember(workspaceId, member.id(), "member");
    UUID invitation = insertPendingInvitation(workspaceId, member.email());
    String rawToken = "leave-invites-" + invitation;
    jdbcTemplate.update(
        "UPDATE workspace_invitations SET token_hash = encode(sha256(convert_to(?, 'UTF8')), 'hex')"
            + " WHERE id = ?",
        rawToken,
        invitation);

    mockMvc
        .perform(authorized(delete("/api/workspaces/{id}/members/me", workspaceId), member.id()))
        .andExpect(status().isOk());

    assertThat(readInvitation(invitation))
        .containsEntry("status", "revoked")
        .containsEntry("revoked_by_user_id", member.id());
    mockMvc
        .perform(
            authorized(post("/api/invitations/accept"), member.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + rawToken + "\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("INVITATION_REVOKED"));
    assertThat(readRoles(workspaceId)).containsExactly("owner");
  }

  @Test
  @DisplayName("이미 참여 중인 워크스페이스의 사용된 초대를 수락하면 HTTP 409와 함께 해당 워크스페이스의 slug를 반환한다")
  void acceptUsedInvitationAsMemberReturnsWorkspaceSlug() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-accept-again");
    UserProfile member = user("members-accept-again@momens.works", "홍길동");
    addMember(workspaceId, member.id(), "member");
    UUID invitation = insertPendingInvitation(workspaceId, member.email());
    String rawToken = "accept-again-" + invitation;
    jdbcTemplate.update(
        "UPDATE workspace_invitations SET status = 'accepted', accepted_at = NOW(),"
            + " token_hash = encode(sha256(convert_to(?, 'UTF8')), 'hex') WHERE id = ?",
        rawToken,
        invitation);

    mockMvc
        .perform(
            authorized(post("/api/invitations/accept"), member.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + rawToken + "\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_MEMBER_ALREADY_EXISTS"))
        .andExpect(jsonPath("$.error.details.slug").value("web-members-accept-again"));
  }

  @Test
  @DisplayName(
      "로그인한 계정의 이메일과 초대받은 이메일이 일치하지 않는 상태에서 인증번호 없이 초대를 수락하면 HTTP 403을 반환하며 초대받은 이메일은 일부를 마스킹한 형태로만 제공한다")
  void acceptWithOtherEmailReturnsOnlyMaskedEmail() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-masked");
    UserProfile other = user("members-masked-other@momens.works", "홍길동");
    UUID invitation = insertPendingInvitation(workspaceId, "invited-address@momens.works");
    String rawToken = "masked-" + invitation;
    jdbcTemplate.update(
        "UPDATE workspace_invitations SET token_hash = encode(sha256(convert_to(?, 'UTF8')), 'hex')"
            + " WHERE id = ?",
        rawToken,
        invitation);

    mockMvc
        .perform(
            authorized(post("/api/invitations/accept"), other.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + rawToken + "\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("INVITATION_EMAIL_MISMATCH"))
        .andExpect(jsonPath("$.error.details.length()").value(1))
        .andExpect(jsonPath("$.error.details.masked_email").value("i•••@momens.works"));
  }

  @Test
  @DisplayName("owner가 나가려 하면 409로 거부하고 owner와 대기 중인 초대를 유지한다")
  void leaveRejectsOwner() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-leave-owner");
    UserProfile owner = user("members-leave-stay@momens.works", "소유자");
    addMember(workspaceId, owner.id(), "owner");
    UUID invitation = insertPendingInvitation(workspaceId, owner.email());

    mockMvc
        .perform(authorized(delete("/api/workspaces/{id}/members/me", workspaceId), owner.id()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_OWNER_CANNOT_LEAVE"));

    assertThat(readRole(workspaceId, owner.id())).isEqualTo("owner");
    assertThat(readInvitation(invitation)).containsEntry("status", "pending");
  }

  @Test
  @DisplayName("멤버가 아닌 요청자가 나가려 하면 403과 필요한 최소 역할을 함께 응답한다")
  void leaveRejectsCallerWhoIsNotMember() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-leave-stranger");
    UserProfile stranger = user("members-leave-stranger@momens.works", "비멤버");
    addMember(workspaceId, user("members-leave-host@momens.works", "소유자").id(), "owner");

    mockMvc
        .perform(authorized(delete("/api/workspaces/{id}/members/me", workspaceId), stranger.id()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("AUTH_FORBIDDEN"))
        .andExpect(jsonPath("$.error.details.required_role").value("member"));
  }

  @Test
  @DisplayName("초대할 이메일에 해당하는 계정이 없으면 404를 반환한다")
  void inviteReturnsNotFoundWhenInviteeHasNoAccount() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-invite-absent");
    UserProfile admin = user("members-invite-absent-admin@momens.works", "관리자");
    addMember(workspaceId, admin.id(), "admin");

    mockMvc
        .perform(
            authorized(post("/api/workspaces/{id}/invite", workspaceId), admin.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"email\":\"members-invite-absent-target@momens.works\",\"role\":\"member\"}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_INVITEE_NOT_FOUND"));
  }

  @Test
  @DisplayName("초대할 이메일을 사용하는 사용자가 여러 명이면 한 명을 고르지 않고 409를 반환한다")
  void inviteReturnsConflictWhenEmailIsAmbiguous() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-invite-ambiguous");
    UserProfile admin = user("members-invite-ambiguous-admin@momens.works", "관리자");
    addMember(workspaceId, admin.id(), "admin");
    String email = "members-invite-ambiguous-target@momens.works";
    userService.findOrCreateByIdentity(
        IdentityProvider.GOOGLE, "sub-ambiguous-first", email, "홍길동", null);
    userService.findOrCreateByIdentity(
        IdentityProvider.GOOGLE, "sub-ambiguous-second", email, "김철수", null);

    mockMvc
        .perform(
            authorized(post("/api/workspaces/{id}/invite", workspaceId), admin.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"role\":\"member\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("USER_EMAIL_AMBIGUOUS"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM workspace_members WHERE workspace_id = ?",
                Integer.class,
                workspaceId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("대상 멤버가 이미 다른 role로 참여 중이면 409를 반환한다")
  void inviteReturnsConflictWhenMemberHasAnotherRole() throws Exception {
    UUID workspaceId = insertWorkspace("web-members-invite-conflict");
    UserProfile admin = user("members-invite-conflict-admin@momens.works", "관리자");
    UserProfile target = user("members-invite-conflict-target@momens.works", "대상자");
    addMember(workspaceId, admin.id(), "admin");
    addMember(workspaceId, target.id(), "member");

    mockMvc
        .perform(
            authorized(post("/api/workspaces/{id}/invite", workspaceId), admin.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"email\":\"members-invite-conflict-target@momens.works\",\"role\":\"admin\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("WORKSPACE_MEMBER_ROLE_CONFLICT"));
  }

  private ResultActions transferOwnership(UUID workspaceId, UUID callerId, UUID targetId)
      throws Exception {
    return mockMvc.perform(
        authorized(
            post("/api/workspaces/{id}/members/{userId}/transfer-ownership", workspaceId, targetId),
            callerId));
  }

  private MockHttpServletRequestBuilder authorized(
      MockHttpServletRequestBuilder builder, UUID userId) {
    return builder
        .header("Authorization", "Bearer " + accessTokens.issueAccessToken(userId))
        .header("API-Version", "1");
  }

  private UserProfile user(String email, String name) {
    return userService.findOrCreate(email, name, null);
  }

  private UUID insertWorkspace(String slug) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspaces (id, name, slug) VALUES (?, ?, ?)", id, "모먼스", slug);
    return id;
  }

  private void addMember(UUID workspaceId, UUID userId, String role) {
    jdbcTemplate.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role) VALUES (?, ?, ?)",
        workspaceId,
        userId,
        role);
  }

  private void addMember(UUID workspaceId, UUID userId, String role, Instant joinedAt) {
    jdbcTemplate.update(
        "INSERT INTO workspace_members (workspace_id, user_id, role, created_at, updated_at)"
            + " VALUES (?, ?, ?, ?, ?)",
        workspaceId,
        userId,
        role,
        Timestamp.from(joinedAt),
        Timestamp.from(joinedAt));
  }

  private UUID insertPendingInvitation(UUID workspaceId, String email) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO workspace_invitations (id, workspace_id, email, role, token_hash, expires_at)"
            + " VALUES (?, ?, ?, 'member', ?, ?)",
        id,
        workspaceId,
        email,
        id.toString(),
        Timestamp.from(Instant.now().plusSeconds(3600)));
    return id;
  }

  private Map<String, Object> readInvitation(UUID invitationId) {
    return jdbcTemplate.queryForMap(
        "SELECT status, revoked_by_user_id FROM workspace_invitations WHERE id = ?", invitationId);
  }

  private String readRole(UUID workspaceId, UUID userId) {
    return jdbcTemplate.queryForObject(
        "SELECT role FROM workspace_members WHERE workspace_id = ? AND user_id = ?",
        String.class,
        workspaceId,
        userId);
  }

  private List<String> readRoles(UUID workspaceId) {
    return jdbcTemplate.queryForList(
        "SELECT role FROM workspace_members WHERE workspace_id = ?", String.class, workspaceId);
  }
}
