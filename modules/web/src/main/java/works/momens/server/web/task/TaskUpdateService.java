package works.momens.server.web.task;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.project.task.TaskErrorCode;
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskScope;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.project.taskupdate.CreateTaskUpdateCommand;
import works.momens.server.project.taskupdate.TaskUpdateDetail;
import works.momens.server.project.taskupdate.TaskUpdateKind;
import works.momens.server.project.taskupdate.TaskUpdateReader;
import works.momens.server.project.taskupdate.TaskUpdateWriter;
import works.momens.server.web.WorkspaceAccessChecker;
import works.momens.server.workspace.membership.WorkspaceRole;

@Service
@RequiredArgsConstructor
class TaskUpdateService {
  private final TaskReader taskReader;
  private final TaskUpdateReader taskUpdateReader;
  private final TaskUpdateWriter taskUpdateWriter;
  private final WorkspaceAccessChecker workspaceAccessChecker;

  @Transactional(readOnly = true)
  List<TaskUpdateDetail> list(UUID taskId, UUID userId) {
    TaskSnapshot task =
        taskReader
            .findSnapshot(taskId)
            .orElseThrow(() ->
                new BusinessException(
                    TaskErrorCode.TASK_NOT_FOUND, Map.of("task_id", taskId.toString())));
    workspaceAccessChecker.requireRoleAtLeast(task.workspaceId(), userId, WorkspaceRole.MEMBER);
    return taskUpdateReader.listByTaskId(task.id());
  }

  @Transactional
  TaskUpdateDetail create(
      UUID taskId, UUID userId, String body, TaskUpdateKind kind, Map<String, Object> metadata) {
    TaskScope task = requireTaskMember(taskId, userId);
    // 사용자가 작성하는 업데이트는 댓글뿐입니다. 활동 기록은 멘션 원천이 아니어서 이 경로로 받으면 멘션 검증을 거치지 않습니다.
    if (kind == TaskUpdateKind.UPDATE) {
      throw FieldValidationException.forField("kind");
    }
    return taskUpdateWriter.create(
        new CreateTaskUpdateCommand(
            taskId, task.workspaceId(), task.projectId(), userId, body, kind, metadata));
  }

  @Transactional
  void delete(UUID taskId, UUID updateId, UUID userId) {
    requireTaskMember(taskId, userId);
    taskUpdateWriter.delete(taskId, updateId, userId);
  }

  /**
   * 태스크가 속한 워크스페이스를 조회한 뒤 요청자가 해당 워크스페이스의 멤버인지 확인합니다.
   *
   * <p>{@code list}는 소속 프로젝트가 soft delete된 태스크를 제외하는 {@code findSnapshot}을 사용하지만, 이 메서드는 프로젝트의 삭제
   * 여부를 확인하지 않는 {@code findScope}를 사용합니다. 두 경로 모두 태스크 행의 workspace를 기준으로 합니다. 프로젝트의 삭제 여부를 확인하는 기준은
   * MOM-1000에서 통일합니다.
   */
  private TaskScope requireTaskMember(UUID taskId, UUID userId) {
    TaskScope task =
        taskReader
            .findScope(taskId)
            .orElseThrow(() -> new BusinessException(TaskErrorCode.TASK_NOT_FOUND));
    workspaceAccessChecker.requireRoleAtLeast(task.workspaceId(), userId, WorkspaceRole.MEMBER);
    return task;
  }
}
