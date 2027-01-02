# 0027. Signal 검토 완료 처리와 처리 기록의 변경 범위

- 상태: Accepted
- 날짜: 2027-01-02
- 작성자: Kimgyuilli

## 맥락

[ADR-0007](0007-signal-backing-and-module-boundary.md)과 [ADR-0011](0011-signal-evidence-and-task-draft-contract.md)은
처리된 Signal을 다시 보는 화면을 MVP 이후로 미루고, 목록과 상세에서 미처리 Signal만 조회하도록 정했습니다.
모바일 시안에 「검토 완료」 탭이 추가되어, 작업으로 전환하거나 삭제하지 않고 확인만 마친 상태와 처리된 Signal의
조회 범위를 정해야 합니다.

## 결정

- Signal action에 `review`를 추가합니다. 처리 상태는 기존 action과 같이 프로젝트 단위로 관리합니다.
- 「검토 완료」 목록에는 `review`한 Signal과 작업으로 전환한 Signal을 포함합니다. `dismiss`한 Signal은 목록과
  상세에서 조회하지 않습니다.
- `review`한 Signal은 이후 작업으로 전환하거나 `dismiss`할 수 있습니다. 전환과 `dismiss`는 다른 action으로 바꿀
  수 없고, `review`한 Signal을 미처리로 되돌리지 않습니다.
- 처리 기록은 Signal마다 하나이며 마지막 action을 나타냅니다. 이전 `review`는 outbox의 `signal.reviewed`
  이벤트로 시각만 남고, 검토한 사용자는 남지 않습니다.

ADR-0007의 처리된 Signal 목록을 MVP 이후로 둔다는 결정과 ADR-0011의 상세 조회를 미처리 Signal로 제한한다는 결정을
대체합니다. 두 ADR의 나머지 결정은 유지합니다.

## 대안

- 「검토 완료」 탭에 `review`한 Signal만 포함: 작업으로 전환한 Signal을 다시 찾아볼 수 없습니다.
- action마다 처리 기록을 추가: 이력을 한 테이블에서 볼 수 있지만, Signal마다 하나라는 제약으로 보장하던 중복 전환
  방지를 별도로 구현해야 합니다.

## 결과

- 확인만 마친 Signal을 미처리 목록에서 분리하면서 이후에 작업으로 전환할 수 있습니다.
- `momens-worker`의 outbox consumer가 `signal.reviewed`를 처리 대상에서 제외하도록 등록해야 합니다. 등록하기 전에
  발행된 이벤트는 보류 상태로 남습니다.
