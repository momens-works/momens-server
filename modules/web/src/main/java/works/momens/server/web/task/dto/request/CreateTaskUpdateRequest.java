package works.momens.server.web.task.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;
import works.momens.server.project.taskupdate.TaskUpdateKind;

@Schema(description = "웹 작업 업데이트 생성 요청")
public record CreateTaskUpdateRequest(
    @Schema(
            description = "업데이트 본문. `[@표시이름](momens://user/<UUID>)` 링크를 멘션으로 저장합니다.",
            requiredMode = Schema.RequiredMode.REQUIRED)
        String body,
    @Schema(
            description = "업데이트 kind. 사용자는 댓글만 작성할 수 있어 `update`는 400으로 거부합니다.",
            defaultValue = "comment")
        TaskUpdateKind kind,
    @Schema(description = "추가 메타데이터") Map<String, Object> metadata) {}
