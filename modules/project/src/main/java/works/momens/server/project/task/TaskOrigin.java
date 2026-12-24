package works.momens.server.project.task;

import com.fasterxml.jackson.annotation.JsonValue;

public enum TaskOrigin {
  MANUAL("manual"),
  SIGNAL("signal");

  private final String value;

  TaskOrigin(String value) {
    this.value = value;
  }

  @JsonValue
  public String value() {
    return value;
  }
}
