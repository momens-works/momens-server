package works.momens.server.project.task;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TaskCommandTest {

  @Test
  @DisplayName("생성 명령에 status가 없으면 거부한다")
  void createRequiresStatus() {
    assertThatIllegalArgumentException().isThrownBy(() -> createCommand(null));
  }

  @Test
  @DisplayName("수정 명령에 roles가 없으면 거부한다")
  void updateRequiresRoles() {
    assertThatIllegalArgumentException().isThrownBy(() -> updateCommand("title", null));
  }

  @Test
  @DisplayName("부분 수정에서 null을 허용하지 않는 필드를 지정하고 값을 비우면 거부한다")
  void patchRequiresValueWhenNonNullableFieldIsSet() {
    assertThatIllegalArgumentException()
        .isThrownBy(
            () -> patchCommand(null, true, TaskStatus.TODO, false, TaskPriority.MEDIUM, false));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> patchCommand("제목", false, null, true, TaskPriority.MEDIUM, false));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> patchCommand("제목", false, TaskStatus.TODO, false, null, true));
    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            patchCommand(
                "title", false, TaskStatus.TODO, false, TaskPriority.MEDIUM, false, null, true));
  }

  @Test
  @DisplayName("제목이 최대 길이와 같으면 생성·부분 수정·수정 명령 모두 허용한다")
  void acceptsTitleAtMaxLength() {
    String atMaxLength = "가".repeat(TaskPolicy.TITLE_MAX_LENGTH);
    assertThatNoException().isThrownBy(() -> createCommand(TaskStatus.TODO, atMaxLength));
    assertThatNoException()
        .isThrownBy(() ->
            patchCommand(atMaxLength, true, TaskStatus.TODO, false, TaskPriority.MEDIUM, false));
    assertThatNoException().isThrownBy(() -> updateCommand(atMaxLength));
  }

  @Test
  @DisplayName("제목이 최대 길이를 넘으면 생성·부분 수정·수정 명령 모두 거부한다")
  void rejectsTitleOverMaxLength() {
    String overMaxLength = "가".repeat(TaskPolicy.TITLE_MAX_LENGTH + 1);
    assertThatIllegalArgumentException()
        .isThrownBy(() -> createCommand(TaskStatus.TODO, overMaxLength));
    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            patchCommand(overMaxLength, true, TaskStatus.TODO, false, TaskPriority.MEDIUM, false));
    assertThatIllegalArgumentException().isThrownBy(() -> updateCommand(overMaxLength));
  }

  private static CreateTaskCommand createCommand(TaskStatus status) {
    return createCommand(status, "제목");
  }

  private static CreateTaskCommand createCommand(TaskStatus status, String title) {
    return new CreateTaskCommand(
        UUID.randomUUID(),
        UUID.randomUUID(),
        title,
        null,
        status,
        null,
        TaskPriority.MEDIUM,
        null,
        null,
        null,
        TaskOrigin.MANUAL,
        null,
        UUID.randomUUID());
  }

  private static UpdateTaskCommand updateCommand(String title) {
    return updateCommand(title, Set.of(TaskRole.PM));
  }

  private static UpdateTaskCommand updateCommand(String title, Set<TaskRole> roles) {
    return new UpdateTaskCommand(
        UUID.randomUUID(),
        title,
        roles,
        null,
        TaskPriority.MEDIUM,
        null,
        TaskStatus.TODO,
        null,
        List.of(),
        null);
  }

  private static PatchTaskCommand patchCommand(
      String title,
      boolean titleSet,
      TaskStatus status,
      boolean statusSet,
      TaskPriority priority,
      boolean prioritySet) {
    return patchCommand(title, titleSet, status, statusSet, priority, prioritySet, null, false);
  }

  private static PatchTaskCommand patchCommand(
      String title,
      boolean titleSet,
      TaskStatus status,
      boolean statusSet,
      TaskPriority priority,
      boolean prioritySet,
      Set<TaskRole> roles,
      boolean rolesSet) {
    return new PatchTaskCommand(
        UUID.randomUUID(),
        title,
        titleSet,
        null,
        false,
        status,
        statusSet,
        priority,
        prioritySet,
        roles,
        rolesSet,
        null,
        false,
        null,
        false,
        null,
        false,
        null,
        false,
        null);
  }
}
