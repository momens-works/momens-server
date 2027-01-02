# 지표 인벤토리

코드가 직접 등록하거나 명시적으로 연결한 Micrometer 지표의 현재 목록입니다. 이름은 exporter가
변환하기 전 Micrometer 이름이며, Spring Boot가 자동으로 제공하는 JVM·HTTP·DB 지표는 포함하지
않습니다. 설정 키는 지표가 아니므로 이 목록에서 다루지 않습니다.

지표의 의미와 설계 배경은 표에 복제하지 않고 다음 문서를 따릅니다.

- Minsu 생성·원장 운영: [운영 준비 대장](../prod-readiness-ledger.md#minsu-활성화와-복구)
- Signal push 소비·발송: [운영 준비 대장](../prod-readiness-ledger.md#signal-push-운영)

## Minsu

| 지표 이름 | 계기 | 태그 | 무엇을 판단하는 값인가 |
| --- | --- | --- | --- |
| `momens.minsu.llm.config.valid` | gauge | `use.case` (`signal_task_draft`, `signal_digest`, `signal_urgency`), `enabled`, `provider`, `model` | 호출 용도별 LLM 배포 설정의 유효성을 확인한다. 기능이 비활성화된 경우에는 유효한 설정으로 간주한다. |
| `momens.minsu.llm.tokens` | summary (`tokens`) | `use.case` (`signal_task_draft`, `signal_digest`, `signal_urgency`), `provider`, `model`, `type` (`prompt`, `candidate`, `thoughts`) | 호출 용도와 모델, token 종류별 사용량 분포를 판단한다. |
| `momens.minsu.task.draft.requests` | counter | `outcome`, `fallback.reason` | provider를 호출하지 않은 경로까지 포함해 task draft 요청이 어떤 결과로 끝났는지 판단한다. |
| `momens.minsu.task.draft.generate` | timer | `provider`, `model`, `prompt.version`, `mode`, `outcome`, `fallback.reason`, `finish.reason`, `error` | provider 경계의 소요 시간과 경로·결과별 성공 및 실패 분포를 판단한다. |
| `momens.minsu.signal.digest.generate` | timer | `provider`, `model`, `prompt.version`, `outcome`, `error` | 요약 문단 생성 과정에서 provider 호출의 소요 시간과 호출 결과별 분포를 확인한다. |
| `momens.minsu.signal.digest.completion.attempts` | summary (`attempts`) | `completion.reason` (`generated`, `retry_exhausted`, `invalid_config`, `insufficient_context`, `deadline_exceeded`) | 요약 문단 생성 작업이 종료되기까지의 시도 횟수 분포를 종료 사유별로 확인한다. |
| `momens.minsu.signal.urgency.evaluate` | timer | `provider`, `model`, `prompt.version`, `outcome`, `error` | 시급도 평가에서 provider 호출의 소요 시간과 호출 결과별 분포를 확인한다. |
| `executor.completed` | counter (`tasks`) | `name` (`minsu-draft-drain`, `minsu-signal-digest`, `minsu-signal-urgency`) | 호출 용도별 비동기 생성 실행기가 완료한 작업 누적 수를 판단한다. |
| `executor.active` | gauge (`threads`) | `name` (`minsu-draft-drain`, `minsu-signal-digest`, `minsu-signal-urgency`) | 호출 용도별 비동기 생성 실행기에서 현재 작업을 실행 중인 thread 수를 판단한다. |
| `executor.queued` | gauge (`tasks`) | `name` (`minsu-draft-drain`, `minsu-signal-digest`, `minsu-signal-urgency`) | 호출 용도별 비동기 생성 실행기에서 시작을 기다리는 작업 수를 판단한다. |
| `executor.queue.remaining` | gauge (`tasks`) | `name` (`minsu-draft-drain`, `minsu-signal-digest`, `minsu-signal-urgency`) | 표준 바인더가 등록하지만, 현재 무제한 `LinkedBlockingQueue`에서는 값이 사실상 `Integer.MAX_VALUE`에 가까워 수용량·포화 판단에는 사용하지 않는다. |
| `executor.pool.size` | gauge (`threads`) | `name` (`minsu-draft-drain`, `minsu-signal-digest`, `minsu-signal-urgency`) | 호출 용도별 비동기 생성 실행기의 현재 thread 수를 판단한다. |
| `executor.pool.core` | gauge (`threads`) | `name` (`minsu-draft-drain`, `minsu-signal-digest`, `minsu-signal-urgency`) | 호출 용도별 비동기 생성 실행기의 core thread 설정을 판단한다. |
| `executor.pool.max` | gauge (`threads`) | `name` (`minsu-draft-drain`, `minsu-signal-digest`, `minsu-signal-urgency`) | 호출 용도별 비동기 생성 실행기의 최대 thread 설정을 판단한다. |
| `momens.minsu.task.draft.drain.hung.attempts` | gauge | 없음 | wall-clock 상한을 넘긴 뒤에도 반환하지 않아 실행 슬롯을 점유한 시도 수를 판단한다. |
| `momens.minsu.task.draft.drain.heartbeat.age` | gauge (`seconds`) | 없음 | drain scheduler의 마지막 성공 주기 이후 경과 시간으로 정지·지속 실패를 판단한다. |
| `momens.minsu.signal.digest.hung.attempts` | gauge | 없음 | 요약 문단 생성에서 wall-clock 상한을 넘긴 뒤에도 반환하지 않아 실행 슬롯을 점유한 시도 수를 판단한다. |
| `momens.minsu.signal.digest.heartbeat.age` | gauge (`seconds`) | 없음 | 요약 문단 생성 scheduler가 마지막으로 예외 없이 끝난 주기 이후 경과 시간으로 정지와 예외로 끝나는 주기의 반복을 판단한다. |
| `momens.minsu.signal.urgency.hung.attempts` | gauge | 없음 | 시급도 평가에서 wall-clock 상한을 넘긴 뒤에도 반환하지 않아 실행 슬롯을 점유한 시도 수를 판단한다. |
| `momens.minsu.signal.urgency.heartbeat.age` | gauge (`seconds`) | 없음 | 시급도 평가 scheduler가 마지막으로 예외 없이 끝난 주기 이후 경과 시간으로 정지와 예외로 끝나는 주기의 반복을 판단한다. |
| `momens.minsu.task.draft.generations` | gauge | `status` (`pending`, `processing`) | 미종료 원장의 대기·처리 중 적체를 판단한다. 인스턴스별 같은 전역 값이므로 합이 아니라 최댓값으로 본다. |
| `momens.minsu.task.draft.oldest.unfinished.age` | gauge (`seconds`) | 없음 | 가장 오래된 미종료 원장의 나이로 drain 정지를 판단한다. |
| `momens.minsu.task.draft.expired.leases` | gauge | 없음 | 현재 lease가 만료된 `processing` 원장의 수를 판단한다. |
| `momens.minsu.task.draft.expired.lease.max.age` | gauge (`seconds`) | 없음 | 가장 오래 만료된 lease의 나이로 회수 지연을 판단한다. |
| `momens.minsu.task.draft.deadline.exceeded.generations` | gauge | 없음 | `read_deadline_at`을 지났지만 아직 종료되지 않은 원장이 있는지 판단한다. |
| `momens.minsu.task.draft.snapshot.age` | gauge (`seconds`) | 없음 | 마지막 성공 스냅샷 이후 경과 시간으로 나머지 원장 gauge의 신선도를 판단한다. |
| `momens.minsu.task.draft.completion.attempts` | summary (`attempts`) | `completion.reason` | `_count`로 사유별 종료 건수를, `_sum`으로 종료된 원장이 소모한 claim 수를 판단한다. |
| `momens.minsu.task.draft.retry.exhaustions` | counter | `failure.reason` (`timeout`, `provider_error`, `invalid_response`, `invalid_output`, `none`) | 재시도 상한에 도달한 원인이 timeout·provider·응답·출력 중 어디에 치우치는지 판단한다. |
| `momens.minsu.task.draft.reclaims` | counter | 없음 | lease 만료로 회수한 작업 수를 판단한다. `stale.results`와 함께 lease 길이를 평가한다. |
| `momens.minsu.task.draft.stale.results` | counter | 없음 | claim token 불일치로 버린 결과 수를 판단한다. `reclaims`와 함께 lease 길이를 평가한다. |
| `momens.minsu.task.draft.enrollments` | counter | `outcome` (`success`, `failure`) | 원장 적재 실패율로 fail-closed 선택의 운영 비용을 판단한다. |
| `momens.minsu.task.draft.deadline.projections` | counter | 없음 | 읽기 투영이 deadline 초과로 `ready`를 반환한 횟수를 판단한다. 0이 정상이다. |
| `momens.minsu.task.draft.claim.wait.duration` | timer | 없음 | `next_attempt_at`부터 실제 claim까지의 지연으로 scheduler 적체를 판단한다. |
| `momens.minsu.task.draft.generation.duration` | timer | 없음 | 원장 적재부터 task 반영까지의 end-to-end 지연을 판단한다. |

### Minsu 관측 시 해석

provider Observation은 lazy client 생성부터 응답까지 포함한다. provider에 진입하지 않은 fallback은
요청 counter만 남긴다. metric/tag/span/event에 식별자·prompt·입력·응답 원문을 넣지 않는다.
로그에도 source 원문·URL·credential·token을 남기지 않는다.

- 미종료 건수/최대 나이, 만료 lease, deadline 초과, heartbeat와 지표 snapshot age를 함께 본다.
  pending만 보면 processing에서 멈춘 작업을 놓친다.
- 요약 문단 생성과 시급도 평가의 heartbeat는 LLM 설정 무효, 빈 슬롯 없음, LLM 호출 실패에도 갱신된다. 이 셋은 각각
  `momens.minsu.llm.config.valid`(`use.case=signal_digest`, `signal_urgency`), `momens.minsu.signal.digest.hung.attempts`와
  `momens.minsu.signal.urgency.hung.attempts`, `momens.minsu.signal.digest.generate`와
  `momens.minsu.signal.urgency.evaluate`의 `outcome`으로 본다.
- retry_exhausted의 사유 구성비, user_edited, claim 대기·전체 생성 지연으로 품질과 속도를 판단한다.
- provider 호출 수 / 종료 건수는 중복 실행 비용의 추정치이며 진행 중 작업이 분모에서 빠진다.
- reclaim과 stale이 함께 오르면 lease 길이·갱신을 검토한다. 적재 실패율은 fail-closed 영향을 본다.
- deadline 읽기 투영은 정상적으로 0이어야 한다. 경보 기준·구현은 **MOM-0832**에서 다룬다.

## Notification

| 지표 이름 | 계기 | 태그 | 무엇을 판단하는 값인가 |
| --- | --- | --- | --- |
| `momens.notification.push.delivery.completion.attempts` | summary (`attempts`) | `outcome` (`sent`, `failed`, `cancelled`), `completion.reason` (`none`, `invalid_token`, `retry_exhausted`, `installation_mismatch`, `event_unavailable`, `recipient_not_member`) | `_count`로 결과·사유별 종료 건수를, `_sum`으로 종료된 delivery가 소모한 claim 수를 판단한다. |
| `momens.notification.push.delivery.reclaims` | counter | 없음 | lease 만료로 회수한 delivery 수를 판단한다. 회수 직후 시도 한도나 설치 불일치로 바로 닫히는 행도 포함한다. `stale.results`와 함께 lease 길이를 평가한다. |
| `momens.notification.push.delivery.retry.exhaustions` | counter | `failure.reason` (`invalid_argument`, `third_party_auth_error`, `internal`, `quota_exceeded`, `unavailable`, `none`) | 재시도 한도에 걸린 원인이 payload 오류·FCM 장애·할당량 중 어디에 치우치는지 마지막 시도의 FCM 오류 코드로 판단한다. |
| `momens.notification.push.delivery.stale.results` | counter | 없음 | claim token 불일치로 반영하지 않은 lease 갱신·결과 기록·취소 수를 판단한다. `reclaims`와 함께 lease 길이를 평가한다. |
| `momens.notification.push.delivery.pending` | gauge | 없음 | 미종료 delivery 적체를 판단한다. |
| `momens.notification.push.delivery.oldest.pending.age` | gauge (`seconds`) | 없음 | 가장 오래된 미종료 delivery의 나이로 발송 정지를 판단한다. |
| `momens.notification.push.delivery.snapshot.age` | gauge (`seconds`) | 없음 | 마지막 성공 스냅샷 이후 경과 시간으로 위 두 gauge의 신선도를 판단한다. |
| `momens.notification.push.oldest.unconsumed.age` | gauge (`seconds`) | 없음 | 폴링이 소비 직전에 본 가장 오래된 미소비 outbox event의 나이로 소비 지연을 판단한다. 밀린 event가 없거나 아직 안전 지연을 지난 event가 없으면 0이다. |
| `momens.notification.push.poll.heartbeat.age` | gauge (`seconds`) | 없음 | 폴링이 마지막으로 예외 없이 끝난 주기 이후 경과 시간으로 정지·지속 실패를 판단한다. |
| `momens.notification.push.fcm.send` | timer | `outcome` (`completed`, `call_failed`), `error` (항상 `none`) | FCM multicast 호출 1회의 소요 시간과 호출 자체의 실패를 판단한다. 실패한 호출의 오류 코드는 로그로 본다. |

### Notification 관측 시 해석

- push가 꺼진 채 기동하면 `oldest.unconsumed.age`, `poll.heartbeat.age`, `fcm.send`는 등록되지 않는다. 원장
  gauge는 push 설정과 무관하게 등록돼 push를 끈 뒤 남은 pending을 보여 준다.
- 원장 gauge는 인스턴스마다 같은 전역 값을 보고하므로 합이 아니라 최댓값으로 본다.
- `oldest.unconsumed.age`는 각 인스턴스가 직전에 소비한 배치를 기준으로 기록한다. 소비 잠금을 먼저 잡은 인스턴스가 밀린 구간의 값을
  내고 다른 인스턴스는 0에 가깝게 내므로, 역시 최댓값으로 본다.
- 미종료 건수/최대 나이와 heartbeat, 스냅샷 나이를 함께 본다. claim된 채 멈춘 delivery도 `pending`이라 나이에 잡힌다.
- push를 다시 켜면 그동안 쌓인 outbox event를 따라잡는 동안 `oldest.unconsumed.age`가 높게 시작해 줄어든다.
  heartbeat는 이 구간에서도 정상으로 보인다.
- reclaim과 stale이 함께 오르면 처리 lease 길이를 검토한다.
