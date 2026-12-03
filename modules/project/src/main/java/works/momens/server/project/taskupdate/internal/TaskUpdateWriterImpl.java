package works.momens.server.project.taskupdate.internal;

import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.project.mention.MentionParser;
import works.momens.server.project.mention.MentionedMemberValidator;
import works.momens.server.project.task.TaskErrorCode;
import works.momens.server.project.taskupdate.CreateTaskUpdateCommand;
import works.momens.server.project.taskupdate.TaskUpdateDetail;
import works.momens.server.project.taskupdate.TaskUpdateKind;
import works.momens.server.project.taskupdate.TaskUpdateWriter;

@Service
@RequiredArgsConstructor
class TaskUpdateWriterImpl implements TaskUpdateWriter {

  private final TaskUpdateRepository taskUpdateRepository;
  private final TaskUpdateMentionRepository taskUpdateMentionRepository;
  private final MentionedMemberValidator mentionedMemberValidator;

  @Override
  @Transactional
  public TaskUpdateDetail create(CreateTaskUpdateCommand command) {
    String body = command.body();
    if (body == null || body.trim().isEmpty()) {
      throw FieldValidationException.forField("body");
    }
    TaskUpdate update =
        TaskUpdate.create(
            command.workspaceId(),
            command.projectId(),
            command.taskId(),
            command.authorId(),
            body.trim(),
            command.kind(),
            command.metadata());
    // 멘션은 댓글에서만 추출합니다. 활동 기록(kind=update)의 본문은 멘션 원천이 아닙니다.
    Set<UUID> mentions =
        TaskUpdateKind.COMMENT.value().equals(update.getKind())
            ? MentionParser.extract(update.getBody(), "body")
            : Set.of();
    mentionedMemberValidator.requireMembers(command.workspaceId(), mentions);
    taskUpdateRepository.save(update);
    taskUpdateMentionRepository.saveAll(
        mentions.stream().map(userId -> TaskUpdateMention.of(update, userId)).toList());
    return update.toDetail();
  }

  @Override
  @Transactional
  public void delete(UUID taskId, UUID updateId, UUID userId) {
    TaskUpdate update =
        taskUpdateRepository
            .findByIdAndTaskIdAndDeletedAtIsNull(updateId, taskId)
            .orElseThrow(this::taskNotFound);
    if (!userId.equals(update.getAuthorId())) {
      throw new BusinessException(CommonErrorCode.AUTH_FORBIDDEN);
    }
    update.delete();
  }

  private BusinessException taskNotFound() {
    return new BusinessException(TaskErrorCode.TASK_NOT_FOUND);
  }
}
