package works.momens.server.web.task.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.signal.SignalReader;

@Schema(description = "프로젝트 작업 목록 응답")
public record WebTaskListResponse(
    @Schema(description = "생성 시각 내림차순 작업 목록") List<WebTaskResponse> tasks) {
  public static WebTaskListResponse from(
      List<TaskSnapshot> tasks,
      Map<UUID, SignalReader.Snapshot> originSignalsById,
      Map<UUID, Long> counts) {
    return new WebTaskListResponse(
        tasks.stream()
            .map(task ->
                WebTaskResponse.from(
                    task,
                    originSignalsById.get(task.originSignalId()),
                    counts.getOrDefault(task.id(), 0L)))
            .toList());
  }
}
