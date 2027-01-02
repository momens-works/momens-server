package works.momens.server.web.task.dto.request;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.hibernate.validator.constraints.UniqueElements;
import tools.jackson.databind.annotation.JsonDeserialize;
import works.momens.server.common.api.ExpectedVersionDeserializer;
import works.momens.server.project.task.TaskPolicy;
import works.momens.server.project.task.TaskPriority;
import works.momens.server.project.task.TaskRole;
import works.momens.server.project.task.TaskStatus;

/** PATCH의 누락과 null을 구분하는 웹 task 요청입니다. */
@Schema(description = "웹 작업 수정 요청")
public final class UpdateWebTaskRequest {
  private Long version;

  @Schema(
      description = "조회한 작업 버전. 생략하거나 null이면 요청 처리 중의 동시 변경만 검사합니다.",
      minimum = "0",
      nullable = true)
  @JsonDeserialize(using = ExpectedVersionDeserializer.class)
  @JsonSetter("version")
  public void setVersion(Long value) {
    version = value;
  }

  public Long version() {
    return version;
  }

  @Size(max = TaskPolicy.TITLE_MAX_LENGTH)
  private String title;

  private boolean titleSet;

  private String description;

  private boolean descriptionSet;

  private TaskStatus status;

  private boolean statusSet;

  private TaskPriority priority;

  private boolean prioritySet;

  @Size(min = 1)
  @UniqueElements
  private List<@NotNull TaskRole> roles;

  private boolean rolesSet;

  private UUID milestoneId;

  private boolean milestoneIdSet;

  private UUID assigneeId;

  private boolean assigneeIdSet;

  @UniqueElements private List<@NotNull UUID> collaboratorIds;

  private boolean collaboratorIdsSet;

  private LocalDate dueDate;

  private boolean dueDateSet;

  private UUID stateId;
  @UniqueElements private List<@NotNull UUID> labelIds;
  private LocalDate startDate;
  private boolean startDateSet;

  @Schema(description = "프로젝트 작업 상태 식별자")
  @JsonSetter(value = "state_id", nulls = Nulls.FAIL)
  public void setStateId(UUID value) {
    stateId = value;
  }

  @ArraySchema(
      arraySchema = @Schema(description = "교체할 프로젝트 라벨 식별자 목록. 빈 배열이면 모두 제거합니다."),
      uniqueItems = true)
  @JsonSetter(value = "label_ids", nulls = Nulls.FAIL)
  public void setLabelIds(List<UUID> value) {
    labelIds = value;
  }

  @Schema(description = "시작일. null이면 시작일을 제거합니다.", format = "date")
  @JsonSetter("start_date")
  public void setStartDate(LocalDate value) {
    startDate = value;
    startDateSet = true;
  }

  public UUID stateId() {
    return stateId;
  }

  public List<UUID> labelIds() {
    return labelIds;
  }

  public LocalDate startDate() {
    return startDate;
  }

  @Schema(hidden = true)
  public boolean startDateSet() {
    return startDateSet;
  }

  @Schema(
      description = "작업 제목. 빈 문자열은 기존 값을 유지하며 null은 허용하지 않습니다.",
      maxLength = TaskPolicy.TITLE_MAX_LENGTH)
  @JsonSetter("title")
  public void setTitle(String value) {
    title = value;
    titleSet = true;
  }

  @Schema(description = "작업 설명. null이면 설명을 제거합니다. `[@표시이름](momens://user/<UUID>)` 링크는 멘션으로 저장합니다.")
  @JsonSetter("description")
  public void setDescription(String value) {
    description = value;
    descriptionSet = true;
  }

  @Schema(description = "작업 상태. 생략하면 기존 값을 유지하며, null은 허용하지 않습니다.")
  @JsonSetter("status")
  public void setStatus(TaskStatus value) {
    status = value;
    statusSet = true;
  }

  @Schema(description = "작업 우선순위. 생략하면 기존 값을 유지하며, null은 허용하지 않습니다.")
  @JsonSetter("priority")
  public void setPriority(TaskPriority value) {
    priority = value;
    prioritySet = true;
  }

  @ArraySchema(
      arraySchema = @Schema(description = "role 목록. 생략하면 기존 값을 유지하며, null은 허용하지 않습니다."),
      minItems = 1,
      uniqueItems = true)
  @JsonSetter("roles")
  public void setRoles(List<TaskRole> value) {
    roles = value;
    rolesSet = true;
  }

  @Schema(description = "마일스톤 식별자. null이면 연결을 해제합니다.", format = "uuid")
  @JsonSetter("milestone_id")
  public void setMilestoneId(UUID value) {
    milestoneId = value;
    milestoneIdSet = true;
  }

  @Schema(description = "담당자 식별자. null이면 담당자를 해제합니다.", format = "uuid")
  @JsonSetter("assignee_id")
  public void setAssigneeId(UUID value) {
    assigneeId = value;
    assigneeIdSet = true;
  }

  @ArraySchema(
      arraySchema =
          @Schema(
              description =
                  "협업자 사용자 식별자 목록. 보낸 목록으로 교체하며, 빈 배열이면 협업자를 모두 제거합니다. 생략하면 기존 값을 유지하며, null은 허용하지 않습니다. 새로 추가하는 사용자는 작업의 워크스페이스 멤버여야 하며, 이미 협업자인 사용자는 워크스페이스를 떠났어도 다시 보낼 수 있습니다. 목록 전체를 교체하므로 다른 사람의 변경을 덮어쓰지 않으려면 조회한 version을 함께 보냅니다."),
      schema = @Schema(format = "uuid"),
      uniqueItems = true)
  @JsonSetter("collaborator_ids")
  public void setCollaboratorIds(List<UUID> value) {
    collaboratorIds = value;
    collaboratorIdsSet = true;
  }

  @Schema(description = "마감일. null이면 마감일을 제거합니다.", format = "date")
  @JsonSetter("due_date")
  public void setDueDate(LocalDate value) {
    dueDate = value;
    dueDateSet = true;
  }

  public String title() {
    return title;
  }

  @Schema(hidden = true)
  public boolean titleSet() {
    return titleSet;
  }

  public String description() {
    return description;
  }

  @Schema(hidden = true)
  public boolean descriptionSet() {
    return descriptionSet;
  }

  public TaskStatus status() {
    return status;
  }

  @Schema(hidden = true)
  public boolean statusSet() {
    return statusSet;
  }

  public TaskPriority priority() {
    return priority;
  }

  @Schema(hidden = true)
  public boolean prioritySet() {
    return prioritySet;
  }

  public List<TaskRole> roles() {
    return roles;
  }

  @Schema(hidden = true)
  public boolean rolesSet() {
    return rolesSet;
  }

  public UUID milestoneId() {
    return milestoneId;
  }

  @Schema(hidden = true)
  public boolean milestoneIdSet() {
    return milestoneIdSet;
  }

  public UUID assigneeId() {
    return assigneeId;
  }

  @Schema(hidden = true)
  public boolean assigneeIdSet() {
    return assigneeIdSet;
  }

  public List<UUID> collaboratorIds() {
    return collaboratorIds;
  }

  @Schema(hidden = true)
  public boolean collaboratorIdsSet() {
    return collaboratorIdsSet;
  }

  public LocalDate dueDate() {
    return dueDate;
  }

  @Schema(hidden = true)
  public boolean dueDateSet() {
    return dueDateSet;
  }
}
