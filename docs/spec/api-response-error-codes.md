# API 응답과 에러 코드

이 문서는 `momens-server`의 HTTP JSON API 응답 규격을 정의합니다.
`momens-retrieval`의 gRPC 계약, `momens-worker`의 내부 처리 결과, 외부 webhook payload,
해당 표준의 형식을 따르는 [외부 표준 protocol endpoint](api-versioning.md#외부-표준-protocol-예외)는
이 문서의 범위가 아닙니다.

## 원칙

- 기존 엔드포인트의 **성공 응답 HTTP status와 JSON body shape는 클라이언트가 의존하는 계약**이므로
  유지합니다. 실패 응답은 Legacy compatible 대상을 제외하고 Standard 모드를 사용합니다.
- 성공 응답에는 전역 wrapper(`success`, `data`)를 두지 않습니다.
- Standard 모드에서 클라이언트는 HTTP status와 안정적인 error `code`로 분기합니다.
  `message` 문자열을 파싱하지 않습니다.
- 서버 내부 예외 메시지, SQL, stack trace, secret, 개인정보는 응답에 노출하지 않습니다.
- 각 엔드포인트는 OpenAPI에 성공/실패 예시를 함께 둡니다.

## 응답 모드

실패 응답의 형식은 두 가지입니다.

| 모드 | 사용 대상 | 실패 body |
| --- | --- | --- |
| Standard | Legacy compatible 대상을 제외한 모든 엔드포인트 | `{ "error": { "code": "...", "message": "...", "details": { ... } } }` |
| Legacy compatible | MCP 접근 동의 API(`/api/oauth/interactions`)와 MCP 연결 관리 API(`/api/workspaces/{workspaceId}/mcp-grants`)의 일부 오류 | `{ "error": "..." }` |

Legacy compatible 대상에서도 미인증·무효 토큰과 내부 장애는 Standard 형식입니다. 오류별 형식은 OpenAPI의
해당 operation에서 확인합니다.

새 엔드포인트는 Standard 모드를 사용합니다. 기존 엔드포인트의 모드를 Standard로 바꿀 때는 프론트엔드와
별도 합의가 필요합니다.

## 성공 응답

전역 wrapper는 사용하지 않습니다.

### 단일 리소스

단일 리소스는 직접 반환하거나 이름 있는 wrapper로 감쌉니다.

```json
{
  "id": "5d2f7f3a-5db1-4f2c-8b9e-13607dd1f5e8",
  "name": "Momens"
}
```

wrapper로 감싼 예입니다.

```json
{
  "user": {
    "id": "5d2f7f3a-5db1-4f2c-8b9e-13607dd1f5e8",
    "email": "user@example.com"
  }
}
```

### 목록

목록은 컬렉션 이름으로 감싼 객체를 기본으로 합니다. 빈 목록은 `null`이 아니라 `[]`입니다.

```json
{
  "workspaces": []
}
```

### 명령 성공

반환할 리소스가 없는 성공 응답은 `{ "message": "..." }`를 사용합니다.

```json
{
  "message": "updated"
}
```

새 엔드포인트에서 body가 정말 필요 없는 경우에만 `204 No Content`를 고려합니다.

## 표준 에러 응답

Standard 모드의 에러 응답은 아래 형태를 사용합니다.

```json
{
  "error": {
    "code": "WORKSPACE_NOT_FOUND",
    "message": "워크스페이스를 찾을 수 없습니다.",
    "details": {
      "workspace_id": "5d2f7f3a-5db1-4f2c-8b9e-13607dd1f5e8"
    }
  }
}
```

| 필드 | 필수 | 설명 |
| --- | --- | --- |
| `error.code` | 예 | 클라이언트 분기용 안정 코드 |
| `error.message` | 예 | 사람에게 보여줄 수 있는 설명. 클라이언트가 파싱하지 않음 |
| `error.details` | 아니오 | 필드 오류, 리소스 식별자 등 부가 정보. 민감 정보 금지 |

`details`가 없으면 필드 자체를 생략합니다.

## Legacy compatible 에러 응답

Legacy compatible 대상은 아래 형태를 사용합니다.

```json
{
  "error": "forbidden"
}
```

이 모드에서도 서버 내부에서는 표준 에러 코드를 매핑할 수 있습니다. 단, public body에 `code`를
추가하는 것은 계약 변경으로 보고 별도 합의 후 진행합니다.

## 에러 코드 네이밍

에러 코드는 `DOMAIN_REASON` 형식의 `UPPER_SNAKE_CASE`를 사용합니다.

- 공통 에러는 `COMMON_` prefix를 사용합니다.
- 인증/인가 에러는 `AUTH_` prefix를 사용합니다.
- 도메인 에러는 도메인 이름을 prefix로 사용합니다. 예: `WORKSPACE_`, `MEMORY_`, `SOURCE_`.
- 같은 의미의 에러 코드는 HTTP status가 달라도 재사용하지 않습니다.
- 코드는 삭제하거나 의미를 바꾸지 않습니다. 필요하면 새 코드를 추가합니다.
- 도메인별 에러가 필요한 경우 공통 코드를 그대로 사용하지 않고, 의미가 명확하게 드러나는 도메인 에러 코드를 추가합니다.

## 에러 코드 목록

이 문서에는 구현된 에러 코드를 별도로 나열하지 않습니다. 엔드포인트별로 반환할 수 있는 Standard 모드 에러 코드와 HTTP status는 [OpenAPI 스냅샷](openapi.json)의 operation별 실패 응답 예시에서 확인합니다.

공통 에러 코드는 `CommonErrorCode`에 정의하고, 도메인 에러 코드는 해당 규칙을 소유한 모듈의 공개 계약에 정의합니다.

하위 도메인을 `@NamedInterface`로 공개한 모듈에서는 에러 코드가 하나뿐이더라도 해당 하위 도메인에서 관리합니다. 반면 하위 패키지가 nested `@ApplicationModule`로 구성된 경우에는 다른 모듈에서 참조할 수 없으므로 모듈 루트에 정의합니다.

에러 코드 문자열은 선언된 패키지 이름이 아닌 클라이언트에서 사용하는 도메인 용어를 기준으로 정합니다.

엔드포인트의 호출 경로에서 도달할 수 있는 도메인 에러 코드와 `@ApiException` 선언이 일치하지 않으면 `ApiExceptionConsistencyTest`가 실패합니다. 검증 범위와 조건은 [OpenAPI](openapi.md)의 「선언 검증」 절을 따릅니다. 공통 에러 코드는 이 검증 대상에 포함되지 않습니다. 엔드포인트별 공통 에러 코드의 범위도 아직 정하지 않아 현재는 모든 엔드포인트에 전체 목록이 예시로 표시됩니다. 따라서 공통 에러 코드 예시는 해당 엔드포인트에서 실제로 반환될 수 있음을 의미하지 않습니다.

아직 구현되지 않은 에러 코드는 해당 기능의 설계 문서에서 관리합니다. 구현할 때 `ErrorCode` enum에 추가하고 해당 엔드포인트의 `@ApiException`에 선언합니다.

## 웹 로그인(Authorization Code) 리다이렉트 계약

`GET /api/auth/google/login`, `GET /api/auth/google/callback`, `GET /api/auth/apple/login`, `POST /api/auth/apple/callback`은 브라우저 리다이렉트(302)로 동작하므로 JSON 에러 본문을 쓰지 않습니다. 실패 시 `?error=`에 실패 사유를 포함해 리다이렉트하며, 민감정보는 포함하지 않습니다. `?error=` 값 목록은 OpenAPI 스냅샷의 `completeGoogleLogin`과 `completeAppleLogin` 설명에서 확인합니다.

## 웹 쿠키 세션 갱신·로그아웃·회원 탈퇴 계약

웹은 access 만료 시 refresh 쿠키로 회전 재발급합니다. 로그아웃하거나, 제출한 refresh 쿠키를 거부하거나, 회원 탈퇴에
성공하면 세션 쿠키를 정리합니다. 갱신과 로그아웃은 `/api/auth` 하위라 refresh 쿠키(`Path=/api/auth`)가 전송되며,
토큰이 HttpOnly 쿠키에 있어 요청 본문이 없습니다. same-domain 배포라 CSRF는 SameSite로 충족합니다(별도 토큰 없음).

탈퇴 응답을 받지 못해 다시 요청했을 때, 탈퇴가 이미 완료됐다면 쿠키 상태에 따라 응답이 다릅니다.

- access token이 유효하면 탈퇴 API가 `AUTH_ACCOUNT_DELETED`를 반환합니다.
- access token이 만료됐으면 탈퇴 API는 다른 401을 반환하고, 세션 갱신 API가 `AUTH_ACCOUNT_DELETED`를 반환합니다. 이 응답은
  쿠키도 함께 지우므로 한 번만 받을 수 있습니다.
- 탈퇴에 성공한 응답이나 세션 갱신의 401 응답으로 쿠키가 이미 지워졌으면 두 API 모두 `AUTH_ACCOUNT_DELETED`를 반환하지
  않습니다. 로그인하지 않은 상태와 구분할 수 없습니다.

다시 요청할 때도 처음에 확인한 계정의 `user_id`를 보냅니다. 그 사이 다른 계정으로 로그인했다면
`USER_DELETION_TARGET_MISMATCH`로 거부하며, 이 응답으로는 처음 요청한 탈퇴가 완료됐는지 알 수 없습니다.

갱신·로그아웃·탈퇴의 경로, 성공 status, 오류는 [OpenAPI 스냅샷](openapi.json)의
`webRefreshSession`·`webLogout`·`deleteAccount`에서 확인합니다.

## Validation details

Bean Validation과 `FieldValidationException`을 통한 필드 단위 검증 실패는 `details.fields`에
정리합니다. 각 원소의 `field`는 JSON 요청의 `snake_case` 필드명을 사용하고, `reason`은 사람이
문제를 이해하기 위한 설명으로 제공합니다. 클라이언트는 `reason` 문구나 배열 순서를 분기 기준으로
사용하지 않습니다. 쿼리 파라미터와 경로 변수의 검증 실패도 선언된 이름의 표기와 관계없이
`field`를 `snake_case`로 씁니다.

```json
{
  "error": {
    "code": "COMMON_VALIDATION_FAILED",
    "message": "요청 값이 유효하지 않습니다.",
    "details": {
      "fields": [
        {
          "field": "email",
          "reason": "must be a well-formed email address"
        }
      ]
    }
  }
}
```

요청 body의 enum 또는 날짜 필드를 해당 타입으로 변환할 수 없으면 `field`에 오류가 발생한 필드 이름을 포함해 `COMMON_VALIDATION_FAILED`로 응답합니다. 허용되지 않는 문자열뿐 아니라 숫자, 배열, 객체처럼 문자열이 아닌 값도 동일하게 처리합니다.

날짜 필드는 RFC 3339 full-date 형식(`YYYY-MM-DD`)의 문자열과 `null`만 허용합니다. 날짜와 시각이 포함된 문자열, 빈 문자열, 공백 문자열, 연도가 다섯 자리 이상인 문자열은 거부합니다.

쿼리 파라미터의 검증 실패도 동일한 형식으로 응답합니다. 쿼리 파라미터의 타입 변환에 실패하거나 필수 쿼리 파라미터가 누락되면 타입에 관계없이 `COMMON_VALIDATION_FAILED`를 반환하고, `field`에는 해당 쿼리 파라미터 이름을 포함합니다. `Optional`, 배열, 컬렉션으로 선언된 쿼리 파라미터도 원소의 타입 변환에 실패하면 동일하게 처리합니다. 경로 변수의 타입 변환에 실패한 경우에는 `COMMON_BAD_REQUEST`를 반환합니다.

## 권한 details

`web`의 `WorkspaceAccessChecker`나 `workspace`의 소유권 이전·워크스페이스 삭제가 워크스페이스 권한 부족으로 `AUTH_FORBIDDEN`을 반환할 때는
`details.required_role`에 요청을 처리하는 데 필요한 최소 권한을 포함합니다. 모든 403 응답에 이 필드가 있는 것은 아닙니다.

memory 쓰기의 도메인 인가 거부는 `details`를 포함하지 않고, Signal action의 멤버십 거부는
`details.signal_id`만 포함합니다. 이 경로들의 인가 위치와 응답 형식 통일은 별도 구현 작업이며,
클라이언트는 `AUTH_FORBIDDEN` 코드만으로 `required_role`의 존재를 가정하면 안 됩니다.

```json
{
  "error": {
    "code": "AUTH_FORBIDDEN",
    "message": "권한이 없습니다.",
    "details": {
      "workspace_id": "5d2f7f3a-5db1-4f2c-8b9e-13607dd1f5e8",
      "required_role": "admin"
    }
  }
}
```

`required_role`에는 `workspace_members.role`에 저장하는 소문자 문자열을 사용하며, 값은 `owner`, `admin`, `member` 중 하나입니다. 권한에는 서열이 있으며, `required_role`은 해당 요청을 처리하는 데 필요한 최소 권한을 의미합니다. 예를 들어 값이 `admin`이면 `admin`과 `owner` 권한이 요청을 처리할 수 있습니다.

멤버가 아닌 경우와 멤버이지만 권한이 부족한 경우는 모두 같은 에러 코드로 응답합니다. 두 경우를 별도 코드로 구분하면 클라이언트가 워크스페이스 멤버십 여부를 추론할 수 있으므로 구분하지 않습니다.

## HTTP status 사용 기준

- `200 OK`: 조회, 수정, 명령 성공 응답.
- `201 Created`: 리소스 생성 성공.
- `204 No Content`: 신규 엔드포인트에서 반환 body가 없기로 명시한 경우만 사용.
- `400 Bad Request`: 요청 형식/검증/도메인 입력 오류.
- `401 Unauthorized`: 인증 실패.
- `403 Forbidden`: 권한 없음.
- `404 Not Found`: 리소스 없음.
- `409 Conflict`: 이미 존재함, 상태 전이 불가, 만료/이미 처리됨 등 충돌.
- `429 Too Many Requests`: 허용된 요청 횟수를 초과했거나 최소 재요청 간격을 충족하지 않은 경우.
- `500 Internal Server Error`: 서버 내부 오류.
- `502 Bad Gateway`: 외부 API 또는 downstream 서비스 호출 실패.

403은 요청자의 권한이 부족한 경우에 사용합니다. 요청에서 지정한 대상 리소스를 찾을 수 없으면 404를, 다른 리소스의 속성으로 전달한 참조 값이 유효하지 않으면 400을 사용합니다.

## 구현 시 체크리스트

- 실패 응답은 Standard 에러 응답을 사용합니다.
- JSON 에러 응답으로 반환하는 새 에러 코드를 추가하면 해당 엔드포인트의 `@ApiException`에 선언하고, `./gradlew updateOpenApiSnapshot`으로 OpenAPI 스냅샷을 갱신합니다.
- OpenAPI에 성공 예시와 주요 에러 예시를 함께 추가합니다.

## 태스크·마일스톤 수정 충돌

태스크와 마일스톤의 일반 수정·삭제는 항목 단위의 버전으로 충돌을 검사합니다. 서로 다른 필드를
수정해도 같은 항목의 버전이 바뀌면 충돌입니다. 요청 값이 기존 값과 같아 UPDATE가 발생하지
않더라도 커밋 시 조회한 버전을 검사합니다. 완료 기준 변경과 AI 초안 반영도 태스크
버전에 반영됩니다. 단, AI 초안의 반영 허용 조건은 버전 비교가 아니라 기존 title·role·priority
baseline 비교입니다. 다른 필드만 수정했거나 세 필드를 원래 값으로 되돌렸다면 초안이 반영될 수
있습니다. 버전은 비교용 값이며 클라이언트가 다음 값을 계산하지 않습니다.

마일스톤 소유자 변경도 마일스톤 버전에 반영됩니다. 프로젝트는 버전을 관리하지 않으므로 동시에
들어온 소유자 변경 요청을 차례로 처리하며, 나중에 처리한 목록이 남습니다. 따라서 최신 상태가
반영되지 않은 화면에서 프로젝트 소유자를 변경하면 다른 사용자의 변경을 덮어쓸 수 있습니다.

조회 응답의 `version`을 수정 요청에 함께 보내면 조회 이후의 변경을 감지합니다. 웹 태스크
삭제는 선택 쿼리 파라미터로 전달합니다. HTTP JSON 본문은 생략과 `null`을 허용하고, 삭제 쿼리와
MCP는 생략할 수 있지만 명시적 `null`은 허용하지 않습니다. 버전을 생략하거나 HTTP JSON 본문에
`null`을 보낸 요청은 서버가 읽은 시점부터 저장까지의 동시 변경만 검사하므로, 오래 열어 둔
화면의 덮어쓰기를 막지는 못합니다.
HTTP JSON 버전은 정수 또는 `null`이어야 하며 소수·문자열은 입력 오류입니다. 음수 버전은
필드 검증 오류입니다. 구체적인 입력 위치와 응답 필드는 [OpenAPI](openapi.json)를 따릅니다.
모바일 전체 수정의 204 응답 뒤에는 상세를 다시 조회해 새 버전을 받습니다.

충돌하면 HTTP 409와 `COMMON_CONCURRENT_MODIFICATION`을 반환하고, 해당 요청의 데이터 변경과
outbox 발행을 함께 롤백합니다. 서버는 자동 재시도하지 않습니다. 클라이언트는 최신 내용을
조회하고 사용자가 변경 사항을 확인한 뒤 새 버전으로 요청해야 합니다. 삭제와 수정이 겹치면
충돌로 실패할 수 있으며, 처음 조회할 때 이미 삭제된 항목은 기존 not-found 응답을 유지합니다.
