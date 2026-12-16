package works.momens.server.notification.dispatch;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
enum DeliveryStatus {
  PENDING("pending"),
  SENT("sent"),
  FAILED("failed"),
  CANCELLED("cancelled");

  private final String value;

  String value() {
    return value;
  }

  static DeliveryStatus from(String value) {
    for (DeliveryStatus status : values()) {
      if (status.value.equals(value)) {
        return status;
      }
    }
    throw new IllegalArgumentException("unknown delivery status: " + value);
  }
}
