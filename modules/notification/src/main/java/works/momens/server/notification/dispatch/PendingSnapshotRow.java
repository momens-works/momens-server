package works.momens.server.notification.dispatch;

/** 발송 원장 지표 집계 한 행. 미종료 행이 없으면 건수와 나이 모두 0이다. */
interface PendingSnapshotRow {

  long getPending();

  /** 가장 오래된 미종료 delivery의 나이. 발송 정지를 보는 1차 지표다. claim된 채 멈춘 행도 pending이라 함께 잡힌다. */
  double getOldestPendingAgeSeconds();
}
