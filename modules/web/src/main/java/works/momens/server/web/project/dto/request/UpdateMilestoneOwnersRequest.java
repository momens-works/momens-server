package works.momens.server.web.project.dto.request;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.hibernate.validator.constraints.UniqueElements;
import tools.jackson.databind.annotation.JsonDeserialize;
import works.momens.server.common.api.ExpectedVersionDeserializer;

@Schema(description = "마일스톤 소유자 변경 요청")
public record UpdateMilestoneOwnersRequest(
    @ArraySchema(
            arraySchema =
                @Schema(
                    description =
                        "새 소유자 식별자 목록. 보낸 목록으로 교체합니다. 모두 워크스페이스 멤버여야 하므로, 워크스페이스를 떠난 기존 소유자는 빼고 보냅니다."),
            schema = @Schema(format = "uuid"),
            minItems = 1,
            uniqueItems = true)
        @NotEmpty
        @UniqueElements
        List<@NotNull UUID> ownerUserIds,
    @Schema(
            description = "조회한 마일스톤 버전. 생략하거나 null이면 요청 처리 중의 동시 변경만 검사합니다.",
            minimum = "0",
            nullable = true)
        @JsonDeserialize(using = ExpectedVersionDeserializer.class)
        Long version) {}
