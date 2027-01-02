package works.momens.server.web.signal.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.hibernate.validator.constraints.UniqueElements;
import works.momens.server.project.task.TaskPolicy;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskStatus;

public record ConvertSignalRequest(
    @NotBlank @Size(max = TaskPolicy.TITLE_MAX_LENGTH) String title,
    String description,
    TaskStatus status,
    UUID milestoneId,
    TaskPriority priority,
    @Size(min = 1) @UniqueElements List<@NotNull TaskRole> roles,
    UUID assigneeId,
    LocalDate dueDate,
    LocalDate startDate,
    UUID stateId,
    @UniqueElements List<@NotNull UUID> labelIds) {}
