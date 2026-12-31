package works.momens.server.project.core;

import java.time.LocalDate;
import java.util.UUID;

/**
 * description, summary, targetDate는 대응하는 {@code *Set}이 false이면 유지하고, true이면 값을 적용합니다. 이 세 필드의 null과
 * description·summary의 빈 문자열은 삭제를 뜻합니다. name은 null이거나 비어 있으면, status와 healthStatus는 null이면 유지합니다.
 */
public record UpdateProjectCommand(
    UUID projectId,
    String name,
    String description,
    boolean descriptionSet,
    String summary,
    boolean summarySet,
    LocalDate targetDate,
    boolean targetDateSet,
    ProjectStatus status,
    ProjectHealthStatus healthStatus) {}
