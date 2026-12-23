package works.momens.server.web.task;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.signal.SignalReader;
import works.momens.server.web.task.dto.response.TaskOriginSignalResponse;

/** 작업을 만든 Signal을 찾습니다. 삭제된 Signal은 찾지 않습니다. */
@Component
@RequiredArgsConstructor
class TaskOriginSignals {

  private final SignalReader signalReader;

  public @Nullable TaskOriginSignalResponse find(TaskSnapshot task) {
    return findByTaskId(List.of(task)).get(task.id());
  }

  /** 작업 식별자별로 작업을 만든 Signal을 반환합니다. {@code tasks}는 한 워크스페이스의 작업이어야 하며, 결과에는 Signal을 찾은 작업만 있습니다. */
  public Map<UUID, TaskOriginSignalResponse> findByTaskId(List<TaskSnapshot> tasks) {
    if (tasks.isEmpty()) {
      return Map.of();
    }
    UUID workspaceId = tasks.getFirst().workspaceId();
    List<UUID> signalIds =
        tasks.stream().map(TaskSnapshot::originSignalId).filter(Objects::nonNull).toList();
    Map<UUID, TaskOriginSignalResponse> signalsById =
        signalReader.findLiveByIds(workspaceId, signalIds).stream()
            .collect(Collectors.toMap(SignalReader.Snapshot::id, TaskOriginSignalResponse::from));
    return tasks.stream()
        .filter(task -> signalsById.containsKey(task.originSignalId()))
        .collect(
            Collectors.toMap(TaskSnapshot::id, task -> signalsById.get(task.originSignalId())));
  }
}
