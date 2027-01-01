package works.momens.server.project.core;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Optional;

public enum ProjectStatus {
  ACTIVE("active"),
  ARCHIVED("archived");

  private final String value;

  ProjectStatus(String value) {
    this.value = value;
  }

  public static Optional<ProjectStatus> from(String value) {
    for (ProjectStatus status : values()) {
      if (status.value.equals(value)) {
        return Optional.of(status);
      }
    }
    return Optional.empty();
  }

  @JsonValue
  public String value() {
    return value;
  }
}
