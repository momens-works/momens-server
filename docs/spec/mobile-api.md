# 모바일 API 명세

이 문서는 모바일 앱의 호출 흐름과 상태·재시도·표시 의미를 설명합니다.
요청·응답 필드, 필수 여부, 허용 값과 오류 예시는 [OpenAPI 스냅샷](openapi.json)의 해당 경로에서
확인합니다. Swagger UI와 스냅샷 사용 방법은 [OpenAPI 안내](openapi.md#스냅샷-고정)를 따릅니다.

## 공통

- 시각 값: ISO 8601 UTC의 `Z` 표기로 반환하며, 표시 시간대 변환은 클라이언트가 담당합니다.
- 응답과 에러 형식: [API 응답과 에러 코드](api-response-error-codes.md)를 따릅니다.
- 경로·버전 규칙: [API 버저닝](api-versioning.md)을 따릅니다.

## 값과 화면 표시

### Signal

Signal type에 따라 앱이 다음처럼 화면 라벨을 정합니다. 이 라벨은 처리 상태나 목록 필터가 아닙니다.

| type | 화면 라벨 |
| --- | --- |
| `risk`, `change` | `Needs action` |
| `decision` | `Needs review` |
| `question` | `Needs decision` |

화면설계서의 Signal 카테고리 표시는 `type`의 첫 글자만 대문자로 바꿔 씁니다.

### Material

Signal 근거의 `evidence.source`와 작업의 `materials[].source`는 같은 source_ref 출처라 값 집합이 같습니다.
화면에 표시하는 출처 라벨과 아이콘은 앱이 `source`에서 생성합니다. 연결된 소스 화면은 figma, slack, github,
file을 표시하고, 목록에 없는 값이 와도 화면이 깨지지 않도록 처리합니다.

## 앱 업데이트

### GET /api/mobile/app-update

앱을 실행할 때 호출해 업데이트가 필요한지 확인합니다. `update_required`가 `true`일 때 사용자에게 업데이트를
안내하는 방식은 앱에서 결정합니다.

## 로그인

### POST /api/auth/apple/token

- 최초 Apple 인증 요청 시부터 이름과 이메일에 대한 접근 권한을 모두 요청합니다. identity token에 이메일이 포함되어 있지 않으면 `AUTH_APPLE_EMAIL_NOT_VERIFIED`(401) 오류를 반환합니다.
- Apple은 최초 인증 시에만 사용자 이름을 전달하므로, 앱에서는 모먼스 로그인에 성공할 때까지 이름을 보관해야 합니다. 로그인에 실패하면 Apple 인증부터 다시 진행하고, 새로 발급받은 인증 정보와 기존에 보관한 이름을 함께 전달합니다.

## 모바일 진입

### GET /api/mobile/bootstrap

앱은 `has_workspace`가 `false`이면 웹 이동 안내 화면을 표시하고, `has_workspace`가 `true`이면서 `default_project_id`가 `null`이면 empty view를 표시합니다. 각 화면의 구성과 문구는 앱에서 관리합니다.

앱은 `onboarding_completed`가 `false`이면 코치마크를 표시하고, 사용자가 코치마크를 완료하면
`PUT /api/mobile/me/onboarding-completion`을 호출하여 완료를 기록합니다. 이 요청은 여러 번 보내도 결과가 같으므로
실패하면 다시 보내면 됩니다.

## 계정

### GET /api/mobile/me

workspace와 project 조회에 의존하지 않으므로, 프로젝트 조회에 실패하더라도 계정 정보를 조회할 수 있습니다.

### 회원 탈퇴

1. 앱은 `GET /api/mobile/me/deletion-check`를 호출합니다. `ownership_transfer_required`가 비어 있지 않으면
   탈퇴를 진행하지 않고, 웹 설정에서 소유권을 먼저 이전하도록 안내합니다.
2. `workspaces_to_delete`를 보여주고 함께 삭제하는 데 동의를 받습니다.
3. 동의한 워크스페이스의 식별자를 담아 `POST /api/mobile/me/deletion`을 호출합니다.

확인한 뒤에 소유권을 이전해야 하는 워크스페이스나 동의하지 않은 1인 워크스페이스가 생기면 탈퇴 요청이 409로
거부됩니다. 이때는 1번부터 다시 진행합니다.

탈퇴 요청의 응답을 받지 못했으면 같은 요청을 다시 보냅니다. `AUTH_ACCOUNT_DELETED`(401)를 받으면 탈퇴가 완료된 것입니다.

탈퇴한 뒤에는 다른 기기의 access token으로 보낸 요청과 토큰 갱신도 `AUTH_ACCOUNT_DELETED`로 거부됩니다. access token 만료와 달리
토큰을 갱신해도 복구되지 않으므로 저장된 토큰을 지우고 로그인 화면으로 이동합니다. push 연결은 탈퇴할 때 해제되어 로그아웃 API를
호출하지 않아도 됩니다.

## 시그널

시그널의 처리 상태는 프로젝트의 모든 사용자에게 똑같이 적용됩니다.

### GET /api/mobile/projects/{projectId}/signals

`impact`는 목록 카드의 보조 문구로도 사용합니다.

카드의 상대 시간은 앱이 `created_at`으로 렌더합니다. 「All」 칩을 선택하면 `type`을 보내지 않습니다.

| 탭 | `status` | 숫자 |
| --- | --- | --- |
| 확인 필요 | `unprocessed` | `unprocessed_count` |
| 검토 완료 | `reviewed` | `reviewed_count` |

정렬은 「민수 시급도순」이 `urgency`, 「최신순」이 `latest`, 「오래된 순」이 `oldest`입니다.
작업으로 전환한 시그널도 「검토 완료」 탭에 표시합니다. 탭의 숫자는 타입 칩을 바꿔도 그대로입니다.

### GET /api/mobile/signals/{signalId}

근거 행 헤더는 도구 이름(`source`)으로 표시합니다. 상대 시간 라벨은 앱이 `occurred_at`으로 렌더하고, 근거
개수에 따른 펼침·접힘·빈 상태도 앱이 담당합니다.

### POST /api/mobile/signals/{signalId}/actions/convert-to-task

`generating`을 어떻게 표시할지와 재조회 간격은 앱이 정합니다. 결과를 확인하는 경로는 이 응답과
작업 상세 둘뿐이고, **보드·목록에는 `draft_status`가 없습니다.** 보드 카드의 title은 사용자가
상세에 들어가지 않으면 이전 값인 채로 있다가 다음 목록 조회에서 조용히 바뀝니다.

### POST /api/mobile/signals/{signalId}/actions/dismiss

화면의 버튼 라벨은 `삭제`지만 서버 action 이름은 `dismiss`입니다.

### POST /api/mobile/signals/{signalId}/actions/review

시그널을 「검토 완료」 탭으로 옮깁니다. 옮긴 뒤에도 작업으로 전환하거나 삭제할 수 있습니다.

## 브리프

### GET /api/mobile/projects/{projectId}/brief

브리프의 시그널 집계 기준은 시그널 탭과 다릅니다. 시그널 탭은 프로젝트에 누적된 시그널을 처리 상태별로 보여주고,
브리프는 처리 상태와 관계없이 당일 생성분을 봅니다.

type 칩의 `label`은 위 Signal 카테고리 표시와 같습니다.

`signal_summary.summary`는 시그널 요약 헤더 아래 문단입니다. 민수가 당일 시그널을 바탕으로 생성한 요약
문단입니다. 요약 문단과 시그널 목록에는 항상 동일한 기준일이 적용됩니다.
화면의 "시그널 요약 · N" 헤더 숫자는 `filters`에서 `key`가 `all`인 항목의 `count`로 렌더링합니다(필터 선택과
무관하게 유지).

앱은 `items` 첫 페이지 중 최신 3개만 노출하고 더보기에서 나머지를 펼칩니다. 3개 노출은 화면 정책이며 서버는 첫
페이지 전체를 반환합니다. 커서는 서버만 해석하므로 앱은 내용을 해석하지 않고 그대로 되돌려 보냅니다.

화면의 "현재 우선순위 · N" 헤더 숫자는 `priorities` 배열 길이로 렌더링합니다.

### GET /api/mobile/projects/{projectId}/brief/signal-summary

정렬과 항목 구성은 브리프 본체의 `signal_summary.items`와 같습니다.

더보기는 접힌 상태의 3개 프리뷰를 목록으로 확장하는 동작입니다. 화면설계서의 "드롭다운에서 페이지네이션"은 전체를
한 번에 펼치는 것이 아니라, 목록을 연 뒤 내부 스크롤로 다음 페이지를 이어 조회하는 무한 스크롤을 의미합니다.

브리프 본체가 첫 페이지를 이미 반환하므로 처음 더보기를 열 때 다시 요청하지 않습니다. 필터를 바꾸면 `cursor`
없이 해당 필터의 첫 페이지를 요청합니다. 이후 목록 끝까지 스크롤하면 직전 응답의 `next_cursor`를 `cursor`로
전달해 다음 페이지를 조회하고, 반환된 항목을 기존 목록 뒤에 추가합니다.

## 작업

작업을 바꾸는 요청이 `409 COMMON_CONCURRENT_MODIFICATION`으로 실패하면
[태스크·마일스톤 수정 충돌](api-response-error-codes.md#태스크마일스톤-수정-충돌)의 재조회 절차를 따릅니다.

### GET /api/mobile/projects/{projectId}/tasks

날짜 표시 형식과 요일 계산은 앱이 처리합니다. 로그인한 사용자가 담당자인 태스크만 보려면 bootstrap 응답의
`me.id`를 `assignee_ids`로 전달합니다. 특정 날짜가 마감일인 태스크만 보려면 `due_date_from`과 `due_date_to`에
같은 날짜를 전달합니다.

### POST /api/mobile/projects/{projectId}/tasks

담당자·설명·완료 기준은 생성 후 수정 API로 지정합니다.

### GET /api/mobile/tasks/{taskId}

이 조회는 짧은 간격의 폴링에는 적합하지 않습니다.

설명·소스·질문·다음 행동의 JSON 키는 각각 `purpose`, `materials`, `open_questions`, `next_action`입니다.

앱은 `can_delete`로 삭제 버튼 노출 여부를 정합니다.

### PATCH /api/mobile/tasks/{taskId}

빈 `title`은 상세 화면에서 '새 작업'으로 표시합니다. 완료 상태만 바꿀 때는 완료 기준 토글 엔드포인트를 사용하고,
새로 추가한 완료 기준의 서버 id는 저장 후 상세 조회에서 확인합니다.

## Push 알림

Signal 생성 시 소비 시점 workspace 구성원의 등록된 Android 기기로 FCM push를 발송합니다. 제목과
본문은 저장된 Project와 Signal을 기준으로 서버가 생성합니다.

```text
제목: {프로젝트명}에 새 시그널이 발견되었습니다.
본문: {시그널 제목}
```

data payload:

```json
{
  "notification_type": "signal_created",
  "destination": "signal_detail",
  "signal_id": "signal-uuid",
  "project_id": "project-uuid",
  "workspace_id": "workspace-uuid"
}
```

`notification_type`은 알림이 발생한 이유이고, `destination`은 클릭 시 이동할 화면입니다. 앱은 알림
클릭 시 `signal_id`로 Signal 상세 화면을 엽니다. payload에는 Signal type이 없으므로
상세 조회 후 type을 사용합니다.

서버는 프로젝트명·Signal 제목을 임의로 자르지 않으며 말줄임과 foreground 표시는 앱/OS가 담당합니다.
background/종료 상태의 시스템 표시를 위한 notification과 data payload를 함께 보냅니다.
수신자는 Signal 생성 시점이 아닌 소비 시점의 workspace 구성원 전체이며 역할·생성자 여부로 제외하지
않습니다. 한 사용자의 모든 활성 Android 설치로 보내고, 설치가 없으면 정상적으로 건너뜁니다.

전달은 at-least-once입니다. FCM 성공 뒤 상태 기록 전에 서버가 종료되면 중복 알림이 올 수 있습니다.
매 전송 직전 설치의 활성 상태·소유자를 다시 확인해 계정 이전 시 이전 사용자의 대기 알림을 취소합니다.
수신자가 그 사이 workspace 구성원이 아니게 되었으면 대기 알림을 취소합니다.
동일 사용자의 token 갱신은 최신 token으로 재시도합니다. 운영 한계와 복구는 [운영 준비 대장](../prod-readiness-ledger.md#signal-push-운영)을 따릅니다.

로그아웃할 때 앱은 `POST /api/auth/logout`에 refresh token과 Firebase Installation ID를 함께 보내 세션과 push 연결을 한 번에
정리합니다. 응답을 받지 못했거나 5xx 응답을 받으면 로그아웃을 완료하지 않고 같은 요청을 다시 보냅니다. 재시도에 refresh token이
필요하므로 앱에 저장된 토큰은 로그아웃이 성공한 뒤에 지웁니다.

토큰 갱신이 `AUTH_REFRESH_TOKEN_INVALID`로 실패했을 때도 저장된 토큰을 지우기 전에 로그아웃 API를 호출합니다. 만료되었거나 폐기된
refresh token으로도 push 연결을 해제할 수 있습니다.
