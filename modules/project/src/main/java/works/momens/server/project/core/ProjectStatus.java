package works.momens.server.project.core;

import com.fasterxml.jackson.annotation.JsonValue;

public enum ProjectStatus {
  ACTIVE("active"),
  ARCHIVED("archived");

  private final String value;

  ProjectStatus(String value) {
    this.value = value;
  }

  @JsonValue
  public String value() {
    return value;
  }
}
