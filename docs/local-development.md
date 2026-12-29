# 로컬 개발

이 문서는 로컬에서 `momens-server`를 실행하고 검증하는 방법을 정리합니다.

## 필요 도구

- JDK 21
- Git
- Docker
- 이 레포의 Gradle wrapper

전역 Gradle 대신 레포에 포함된 Gradle wrapper를 사용합니다.

## 기본 명령어

```bash
./gradlew test
./gradlew bootJar
./gradlew bootRun --args='--spring.profiles.active=local'
```

## 로컬 설정

로컬 개발에는 `.env`와 `application-local.yml`을 사용합니다.
`.env`는 커밋하지 않고, 필요한 키는 `.env.example`에 기록합니다.

초기 profile:

```text
application.yml
application-local.yml
application-test.yml
application-prod.yml
```

예상 설정 그룹:

- `server.port`
- `spring.datasource`
- `spring.flyway`
- `management.endpoints.web.exposure`
- `momens.auth`
- `momens.cors`
- `momens.minsu.query`

## 민감 정보 관리

설정 파일은 **구조를 담는 파일**과 **실제 값을 담는 파일**을 분리합니다.

커밋하는 파일:

```text
application.yml
application-local.yml
application-test.yml
application-prod.yml
.env.example
```

커밋하지 않는 파일:

```text
.env
.env.*
application-secret.yml
application-*-secret.yml
```

`application-*.yml`에는 실제 secret을 넣지 않습니다.
대신 환경변수 placeholder만 둡니다.

예:

```yaml
spring:
  datasource:
    url: ${DATABASE_URL}
    username: ${DATABASE_USERNAME}
    password: ${DATABASE_PASSWORD}

momens:
  auth:
    jwt-secret: ${JWT_SECRET}
```

실제 값은 로컬에서는 `.env`, CI에서는 GitHub Actions Secrets, 운영에서는
Kubernetes Secret 또는 이후 도입할 External Secrets를 통해 주입합니다.

개인 DM, 개인 메모, private Git submodule, 별도 private repo로 secret을
전달하거나 저장하지 않습니다.

`.env.example`에는 실제 운영 secret을 두지 않습니다. 로컬 실행을 위한 기본 예시값은
둘 수 있지만, 공유가 필요한 민감 값은 별도 secret 관리 채널을 사용합니다.

## DB

PostgreSQL을 사용합니다.
로컬 개발용 `docker-compose.yml`은 `pgvector/pgvector` 이미지를 사용합니다.

테스트에서는 PostgreSQL Testcontainers를 사용합니다.
H2 호환성을 가정하지 않습니다.

### 마이그레이션 checksum 불일치

Flyway checksum은 주석을 포함한 파일 내용 전체로 계산합니다. 이미 적용된 마이그레이션 파일이
바뀌면(MOM-0839의 `prod-schema` 헤더 추가처럼) 다음 기동에서 checksum 불일치로 실패합니다.
로컬 DB는 `docker-compose.yml`의 `momens-postgres-data` 볼륨에 남아 있으므로 컨테이너를 다시
띄우는 것만으로는 해소되지 않습니다.

```bash
docker compose down -v && docker compose up -d
```

테스트는 Testcontainers로 매번 새 DB를 쓰므로 영향을 받지 않습니다. `dev`와 `prod`는 Flyway가
켜져 있어 같은 문제를 만나는데, DB를 다시 만들 수 없는 `prod`에서는 **이미 적용된 파일을 고치는
순간 다음 배포의 기동이 실패합니다.** 적용된 마이그레이션은 고치지 말고 새 파일을 추가합니다
([데이터 규칙](rules/persistence.md)).

## MCP OAuth 동의 화면

`MOMENS_MCP_CONSENT_URI`에 로컬 FE의 `/oauth/authorize` 절대 주소를 지정합니다.
미설정 시 authorize는 `server_error`를 반환합니다.

MCP 작업 상세 링크의 웹 origin은 `MOMENS_MCP_WEB_BASE_URI`로 별도 지정합니다.
local 기본값은 FE 개발 서버의 `http://localhost:5173`이며 다른 포트를 사용하면 덮어씁니다.
dev·prod에는 실제 웹 origin을 반드시 주입해야 합니다. 경로·query·fragment가 없는 HTTPS 주소를
사용하며, HTTP loopback은 local/test 프로필에서만 허용합니다. dev/prod가 함께 활성화되면
HTTPS가 필요합니다. 명시한 포트는 1~65535여야 합니다. OAuth consent URI 설정과는 독립적입니다.

## 외부 자료 공유와 민수 검색

### 기존 데이터가 있는 환경의 배포 순서

1. 같은 PostgreSQL DB에 서버 Flyway를 먼저 적용하고 공유 설정 API를 준비합니다.
   이전 worker와 진행 중인 수집 작업을 종료한 뒤 worker의 마이그레이션을 000012까지 적용합니다.
2. 새 worker를 시작하기 전에 관리자가 아래 공유 설정 API로 계속 공유할 연결을 지정합니다.
   GitHub는 저장소 이름을, Figma는 허용할 파일 목록을 확인합니다. 전체 연결을 일괄 승인하지 않습니다.
   정리 작업은 공유 동의가 빠진 공개·워크스페이스 근거와 현재 수집 범위를 벗어난 근거를 소프트 삭제하고
   해당 검색 문서와 시그널을 철회합니다.
3. Retrieval의 커서·실패 기록 테이블을 준비합니다. 모든 복제본에
   `includeEvidenceIds=true`를 지원하는 버전을 배포하고 현재 DB로 색인을 다시 구축합니다.
   검색 트래픽을 열기 전에 응답의 각 결과에 `evidenceIds`가 있는지 확인합니다.
   이 목록이 없으면 서버가 해당 결과를 제외합니다.
4. 새 worker를 시작하고 `momens-outbox -action status`로 소비 상태를 확인합니다.
   이전 소비자가 `entity_relation.linked`와 `entity_relation.unlinked`를 처리하지 못했다면
   `retrieval_projection`에 남은 `BLOCKED` 이벤트 중 원인이 `unsupported_event_type`인 해당 ID를 확인합니다.
   새 핸들러가 준비된 뒤 `momens-outbox -action replay -event-id <id>`로 각 이벤트를 재처리하고
   완료 여부를 확인합니다. 이벤트 재처리로 철회된 공유 동의가 복원되지는 않습니다.

### 연결별 공유 설정과 검색 요청

`MOMENS_MINSU_QUERY_RETRIEVAL_URL`에 내부 Retrieval의
HTTP 주소(예시 `http://127.0.0.1:8081`)를 지정합니다. 이 주소에는 질문과 사용자·워크스페이스
식별자가 전달되므로 신뢰하는 내부 서비스만 사용합니다. 주소를 비워 두면 검색은 503을 반환합니다.
`MOMENS_MINSU_QUERY_TIMEOUT` 기본값은 3초입니다.

두 요청 모두 로그인한 사용자의 액세스 토큰과 `API-Version: 1` 헤더를 사용합니다.

1. 외부 연결을 승인한 관리자 또는 소유자가 활성 연결에
   `PUT /api/source-connections/{connectionId}/sharing`으로 설정을 보냅니다.
   예를 들어 GitHub에서 `{"share_with_workspace":true,"repository":"owner/name"}`은
   저장소 하나를 검증하고 워크스페이스 공유를 켭니다. GitHub 이외의 연결은 `repository`를 생략합니다.
   공유 시 같은 워크스페이스의 활성 프로젝트 UUID를 `signal_project_id`에 지정할 수 있습니다.
   생략하면 시그널 대상 지정을 해제합니다. 설정이 바뀌면 worker에 재동기화를 요청합니다.
2. 멤버가 `POST /api/workspaces/{workspaceId}/minsu/query`로
   `{"query":"출시 일정은 언제인가요?","top_k":10}`을 보내 `results`와 `evidence`를 확인합니다.
   답변 생성은 기본적으로 꺼져 있습니다. `MOMENS_MINSU_QUERY_ANSWER_ENABLED=true`이고 공통 LLM 설정이
   유효하면 질문과 상위 근거 최대 10개의 제목·발췌문을 모델에 보냅니다. 생성 실패나 인용 번호 오류가
   있어도 검색 결과는 유지하고 `answer`에 null을 반환합니다.

GitHub 연결은 [OAuth 범위](https://docs.github.com/en/apps/oauth-apps/building-oauth-apps/scopes-for-oauth-apps) 중
`read:user`만 요청합니다. 이 범위만으로 비공개 저장소 접근을 보장할 수 없습니다.
공개 저장소도 `api.github.com`에서 저장소 이름과 `permissions.admin=true`가 확인되어야 합니다.
다른 연결이 이미 사용 중인 저장소나 제공자가 권한 정보를 반환하지 않는 저장소는 지정할 수 없습니다.
`{"share_with_workspace":false,"repository":"owner/name"}`은 저장소 권한을 검증하고
워크스페이스에 공유하지 않고 수집만 지정합니다.

OAuth 재승인 시 공유·시그널 대상·GitHub 저장소 설정이 초기화됩니다.
같은 프로젝트에 다시 공유해도 재승인 시각(`connected_at`)보다 이른 근거가 하나라도 있으면
worker 시그널은 목록·상세·태스크 전환에서 제외됩니다. 근거 시각은 원본 수정 시각을 사용하고,
없으면 원본 생성 시각, DB 생성 시각 순으로 확인합니다. 재승인 시각과 같은 값은 허용합니다.
Figma의 팀이나 허용 파일을 바꾸거나 비활성 연결을 다시 켜면 공유와 시그널 대상을 다시 지정합니다.
파일 순서만 바꾸면 두 설정을 유지합니다.

관리자 또는 소유자는 `{"share_with_workspace":false}`로 토큰이나 외부 호출 없이 공유와
시그널 대상, GitHub 저장소 지정을 해제할 수 있습니다. 철회 직후부터 민수는 이전 색인에 남은
근거도 제외합니다. 이 자료로 worker가 만든 시그널은 목록과 상세에서 숨기고 태스크 전환도 막습니다.
연결 자체를 중단하려면 별도로 연결을 비활성화합니다.

## Figma 연결 설정 (MOM-1016)

OAuth가 완료된 Figma 연결은 `PENDING`입니다. admin/owner가
`POST /api/source-connections/{id}/figma/configure` (`API-Version: 1`)에
`{"team_id":"팀 ID","file_keys":["파일 키"]}`를 보내면 webhook을 등록하고 `ACTIVE`로 전환합니다.
파일 키는 앞뒤 공백·빈 값·중복을 제거하고 대소문자와 순서를 유지합니다.

- `MOMENS_SOURCE_FIGMA_WEBHOOK_ENDPOINT`: 기존 worker의 `/webhooks/figma` 수신 URL.
- `MOMENS_SOURCE_FIGMA_WEBHOOK_PASSCODE`: worker의 `FIGMA_WEBHOOK_PASSCODE`와 **동일한 값**.
- 토큰 암호화 키는 기존 `MOMENS_SOURCE_OAUTH_TOKEN_KEY`를 사용하며 worker와 같아야 합니다.

설정 기본값은 비어 있어 서버 기동을 막지 않습니다. 미설정 시 configure는 Standard 오류
`SOURCE_FIGMA_WEBHOOK_UNCONFIGURED`(500)를 반환합니다. prod 활성화와 provider 검증은 MOM-1275에서
수행하며 수신 endpoint의 소유권은 변경하지 않습니다.

재설정은 새 webhook 등록과 DB 활성화가 끝난 뒤 이전 webhook을 정리합니다. 등록 실패는 기존
설정을 보존하며, 동시 설정·비활성화·OAuth 재연결로 읽었던 상태가 바뀌면 409를 반환하고 이번 요청의
webhook을 보상 삭제합니다. worker 통계·재동기화 시각은 충돌 기준에서 제외하고 갱신하지 않습니다.
재활성화 시 `disabled_at`을 비웁니다. 만료·누락·빈 토큰은 `409 SOURCE_FIGMA_REAUTH_REQUIRED`를
반환하며 재인증이 필요합니다. Figma OAuth 재연결은 기존 설정과 webhook ID를 보존하고 `PENDING`으로
전환합니다.

서버는 만료까지 7일 이내로 남은 access token을 1시간마다 갱신합니다(MOM-1046). Figma는 앱·사용자당
token을 하나만 유지하므로, 갱신과 OAuth 재연결은 같은 Figma 사용자의 모든 연결(다른 워크스페이스·비활성
연결 포함)에 같은 token을 저장합니다. 이미 만료된 token은 갱신하지 않습니다. Figma가 갱신을 거부한
연결(400·401·403)은 만료될 때까지 매 주기 경고 로그를 남기며 재시도하고, 만료 후에는 재연결이 필요합니다.

Figma는 [팀당 webhook을 최대 20개로 제한](https://developers.figma.com/docs/rest-api/webhooks/)합니다.
새 webhook을 먼저 만드는 방식이므로 대상 팀이 이미 한도를 채웠다면 재설정 등록이 실패합니다
(`502 SOURCE_FIGMA_WEBHOOK_FAILED`). 기존 연결 상태·설정과 webhook은 보존됩니다.
운영자는 Figma의 webhook 목록에서 소유자와 실제 사용 여부를 확인하고, 미사용 webhook을 정리해
여유 슬롯을 확보한 뒤 재시도해야 합니다. 사용 중인 기존 webhook을 먼저 삭제해 한도를 우회하지 않습니다.
모두 사용 중이면 안전하게 정리할 수 있는 webhook이 없으므로 팀의 webhook 사용 계획을 조정해야 합니다.

외부 호출 중에는 DB 트랜잭션을 열어 두지 않습니다. DB commit 결과가 불명확하면 별도 트랜잭션으로
저장 여부를 확인합니다. 저장이 확인되면 새 webhook은 보존하고 이전 webhook만 정리합니다.
확인할 수 없을 때는 두 webhook을 보존하고, 이전·신규 webhook ID를 포함한 `action=reconcile` 경고를 남깁니다.
provider POST 결과가 유실되거나 프로세스가 종료되면 잔여 webhook이 생길 수 있으며, 영속적인 정리
재시도는 이번 범위에 포함하지 않습니다. POST는 자동 재시도하지 않습니다.

worker는 아직 `webhook_id`가 아니라 `file_keys`가 처음 일치하는 연결로 이벤트를 수집합니다. 같은 파일을
여러 워크스페이스가 등록하면 이벤트가 한 연결로 섞일 수 있습니다. MOM-1170에서 해결합니다.
