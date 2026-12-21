# OpenAPI

이 문서는 `momens-server` HTTP JSON API의 Swagger/OpenAPI 문서화 규칙을 정의합니다.

## 원칙

- 각 공개 엔드포인트는 OpenAPI에 성공 응답과 주요 실패 응답 예시를 함께 둡니다.
- 성공 응답에는 전역 wrapper(`success`, `data`)를 만들지 않습니다.
- 실패 응답 예시는 [API 응답과 에러 코드](api-response-error-codes.md)의 응답 모드를 따릅니다.
- Swagger/OpenAPI 문서화는 실제 public contract를 설명합니다. 내부 구현 세부사항을 노출하지 않습니다.
- 제품 API의 경로·버전과 MCP/OAuth·well-known 예외는 [API 버저닝](api-versioning.md)을 따릅니다.

## 설명 작성 위치

스키마로 생성되는 정보는 설명에 쓰지 않습니다. 생성되지 않는 의미는 아래 위치 한 곳에만 씁니다.

| 정보 | 위치 |
| --- | --- |
| 코드 상수로 정하는 기본값·상한 | `@Schema`의 `defaultValue`·`maximum` 등. 표현할 수 없으면 설명에 상수를 이어 붙입니다. |
| 필드·파라미터·엔드포인트 동작의 의미 | 각각의 `@Schema`·`@Parameter`·`@Operation` 설명 |
| 상태 코드별 응답의 의미 | `@ApiResponse` 설명. 응답 본문 필드의 의미는 필드의 `@Schema`에 씁니다. |
| 여러 엔드포인트에 걸친 흐름, 앱의 표시 책임 | 클라이언트별 명세(예: [모바일 API 명세](mobile-api.md)) |

## 구성 위치

OpenAPI 공통 설정과 커스터마이저는 실행·조립 모듈인 `app`에 둡니다.

```text
app/src/main/java/works/momens/server/support/openapi
```

기능 모듈에는 해당 기능의 controller, request/response DTO, controller docs interface를 둡니다.

## 인증

보호 API는 Bearer(JWT) 인증을 사용합니다. 문서에서는 이 스킴을 `app`의 `OpenApiConfig`에서 선언하고 전역 `SecurityRequirement`로 적용합니다. 그래서 모든 operation이 기본적으로 인증을 요구하는 것으로 문서에 표시됩니다.

공개 엔드포인트(로그인, 토큰 재발급, 로그아웃 등)는 해당 `XxxControllerDocs`에서 `@SecurityRequirements`(빈 값)로 전역 요구에서 제외합니다.

Swagger의 Authorize 입력창에는 토큰 값만 넣습니다. `Bearer ` 접두사는 springdoc이 붙입니다.

## 의존성 버전 정렬

기능 모듈이 사용하는 `swagger-annotations`와 `app` 런타임의 `swagger-core`/`swagger-models`는 같은
릴리스 버전으로 맞춥니다. 일부 구성요소만 올리면 annotation 기본값을 다른 의미로 해석해 request
schema에 의도하지 않은 `default: null`이 생길 수 있습니다.

- springdoc 또는 Swagger 의존성을 올릴 때 세 구성요소의 런타임 버전을 함께 확인합니다.
- `/api/v3/api-docs`가 OpenAPI 3.1을 유지하고 request object schema에 의도하지 않은 `default`가 없는지
  통합 테스트로 검증합니다.
- 스키마를 생성하는 `ModelResolver`도 OpenAPI 3.1 모드로 생성합니다.
- 문서 생성 문제를 숨기기 위해 OpenAPI 3.0으로 낮추거나 직렬화된 JSON을 후처리하지 않습니다.

## Controller 문서화

공개 API controller는 Swagger annotation을 구현 로직과 분리하기 위해 `XxxControllerDocs` 인터페이스를
둘 수 있습니다.

```java
@Tag(name = "User", description = "사용자 API")
interface UserControllerDocs {

  @Operation(
      operationId = "getMe",
      summary = "내 사용자 정보 조회",
      description = "인증된 사용자 본인의 정보를 조회합니다.")
  @ApiResponse(
      responseCode = "200",
      description = "내 사용자 정보 조회 성공",
      content = @Content(schema = @Schema(implementation = MeResponse.class)))
  @ApiException(value = UserErrorCode.class, codes = {"USER_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  MeResponse getMe(Principal principal);
}
```

실제 controller는 같은 signature로 docs interface를 구현합니다.

```java
@RestController
@RequiredArgsConstructor
class UserController implements UserControllerDocs {

  @Override
  @GetMapping(path = "/api/me", version = "1")
  public MeResponse getMe(Principal principal) {
    // ...
  }
}
```

path는 `/api/me` 단일 경로이며 `version = "1"` mapping을 둡니다.

### operationId

모든 엔드포인트의 `@Operation`에 `operationId`를 명시합니다. 값을 지정하지 않으면 springdoc이 메서드명을 기준으로 자동 생성하며, 이름이 중복되면 뒤에 `_1`을 붙입니다. 이로 인해 다른 엔드포인트를 추가할 때 기존 엔드포인트의 이름이 변경될 수 있습니다. `operationId`는 다음 규칙에 따라 정하며, 결정 배경은 [ADR-0021](../adr/0021-operation-id-naming-convention.md)에서 확인할 수 있습니다.

- `<동사><대상>` 형식의 camelCase를 사용하며, OpenAPI 문서 전체에서 고유해야 합니다.
- 목록 조회에는 `list`, 단건 조회에는 `get`, 생성에는 `create`, 수정에는 `update`, 삭제에는 `delete`를 사용합니다. 적절한 도메인 동사가 있으면 해당 동사를 우선합니다.
- 경로에 클라이언트를 구분하는 세그먼트가 있으면 해당 세그먼트를 `operationId`의 접두사로 사용합니다. `/api/mobile/**`에는 `mobile`, `/api/auth/web/**`에는 `web`, `/api/dev/**`에는 `dev`를 붙입니다. 클라이언트 구분 세그먼트가 없는 `/api/**`에는 접두사를 붙이지 않습니다.
- 접두사는 경로에서만 가져오며, 모듈명이나 클래스명에서는 가져오지 않습니다.
- 상위 자원은 문서에서 대상을 식별하는 데 필요한 범위까지만 이름에 포함합니다.

예를 들어 `PATCH /api/tasks/{taskId}`의 `operationId`는 `updateTask`, `PATCH /api/mobile/tasks/{taskId}`의 `operationId`는 `mobileUpdateTask`로 지정합니다.

`OpenApiOperationIdTest`는 모든 `@Operation`에 `operationId`가 명시되어 있는지와 각 값이 형식 및 접두사 규칙을 준수하는지 검사합니다. 또한 커밋된 스냅샷의 모든 `operationId`가 애너테이션에 명시된 값과 일치하는지도 대조합니다.

## 성공 응답

성공 응답은 실제 response DTO shape 그대로 문서화합니다.

- 단일 리소스 응답은 해당 response DTO를 `@ApiResponse`의 `schema`로 명시합니다.
- body가 없는 성공은 `204 No Content`로 명시합니다.
- 전역 성공 wrapper(`success`, `data`, `CommonApiResponse`)는 사용하지 않습니다.

```java
@ApiResponse(
    responseCode = "200",
    description = "내 사용자 정보 조회 성공",
    content = @Content(schema = @Schema(implementation = MeResponse.class)))
```

## 실패 응답

실패 응답 예시는 `@ApiException`과 `OperationCustomizer`를 사용해 자동으로 생성합니다.

- `@ApiException`의 `value`에는 문서화할 `ErrorCode` enum 클래스를 지정하고, `codes`에는 해당 enum에서
  문서화할 에러 코드를 지정합니다. 같은 메서드에 여러 번 선언할 수 있습니다.
- `OperationCustomizer`는 `ApiExceptionFinder`가 찾은 선언을 `ApiExceptionResolver`로 해석하고, HTTP 상태 코드별 OpenAPI 응답과 예시를 추가합니다.
- `codes`에는 해당 엔드포인트의 호출 경로에서 도달하는 도메인 에러 코드를 모두 지정합니다. 호출 경로에서는 도달하지만 실제로 발생하지 않는 코드도 제외하지 않습니다. 코드의 발생 여부는 코드 외부의 조건에 따라 달라져 테스트로 보장할 수 없기 때문입니다.
- `codes`를 비워 두면 해당 enum의 모든 상수를 문서화합니다. 공통 에러 코드처럼 엔드포인트별 범위가 아직
  정해지지 않은 경우에만 사용하는 과도기적 표현이며, 범위가 정해지면 `codes`를 명시합니다.
- `codes`에 지정한 이름은 컴파일러가 검증하지 않습니다. `ApiExceptionDeclarationTest`에서 해당 이름이
  enum에 존재하는지 확인합니다.
- 응답 body와 예시는 [API 응답과 에러 코드](api-response-error-codes.md)의 Standard 또는
  Legacy compatible 형식을 따릅니다. 필요한 `details`는 포함하되 민감 정보·내부 예외·SQL·stack trace는
  넣지 않습니다.

### 선언 검증

`ApiExceptionConsistencyTest`는 엔드포인트별로 `@ApiException`에 선언된 도메인 에러 코드와 호출 경로에서 도달하는 도메인 에러 코드가 일치하는지 검사합니다. 호출 경로에서 도달하지만 선언에서 누락된 코드나, 선언되어 있지만 호출 경로에서 도달하지 않는 코드가 있으면 테스트가 실패합니다. 선언을 수정한 뒤에는 OpenAPI 스냅샷을 다시 생성해야 합니다. `CommonErrorCode`는 검사 대상에서 제외합니다. 공통 에러 코드는 개별 엔드포인트가 아니라 보안 필터와 Spring MVC, 전역 예외 핸들러에서 발생하며, 어떤 엔드포인트에 어떤 공통 에러 코드를 선언할지 아직 정하지 않았기 때문입니다.

호출 경로는 ArchUnit으로 컴파일된 클래스를 읽고, 컨트롤러 메서드에서 시작해 메서드 호출과 메서드 참조를 따라가며 찾습니다. 인터페이스를 통한 호출은 모든 구현 클래스로 연결하므로 실행 시 선택되지 않는 구현에서 발생하는 에러 코드도 선언 대상에 포함될 수 있습니다.

이 검사는 다음 조건을 모두 충족할 때만 에러 코드를 누락하지 않습니다. 조건을 위반하면 `ReachableDomainErrorCodeCollectorConditionTest`나 `ExceptionCatchingTryBlocksTest`가 실패합니다.

- 탐색을 시작하는 컨트롤러 메서드의 `operationId` 집합이 OpenAPI 스냅샷과 일치해야 합니다. 매핑 애너테이션을 인터페이스 메서드에만 선언하면 이 조건을 충족하지 않습니다.
- 도메인 에러 코드는 메서드 본문에서 enum 상수를 직접 참조해 `BusinessException`을 생성해야 합니다. `values()`나 `valueOf()`로 조회하거나 `BusinessException` 외의 클래스가 필드에 저장하면 안 됩니다.
- 프레임워크가 호출하는 메서드에서는 도메인 에러 코드에 도달하지 않아야 합니다. 애플리케이션 코드의 호출로 도달할 수 없는 메서드와 진입 애너테이션이 붙은 메서드를 함께 검사하므로, 메서드끼리 순환 호출하더라도 검사 대상에서 제외되지 않습니다.
- 도메인 에러 코드를 생성하는 클래스는 외부 라이브러리의 타입을 구현하거나 상속하지 않아야 합니다.
- 도메인 에러 코드에 도달하는 호출을 감싸면서 `BusinessException`이나 그 상위 타입을 잡는 `try` 블록은 `ExceptionCatchingTryBlocks`에 등록해야 합니다.

`try` 블록을 등록할 때는 `catch` 블록을 직접 확인해 처리 방식을 결정합니다. 예외를 JSON 에러 응답이 아닌 다른 응답으로 변환하면 `TRANSLATES`로 등록합니다. 이 블록 내부의 호출로만 도달하는 코드는 선언하지 않습니다. 예외를 다시 던지면 `RETHROWS`로 등록하고, 블록 내부의 호출로 도달하는 코드도 선언합니다. 등록 항목에는 메서드의 전체 이름, 처리 방식, 판단 근거를 기록합니다. 메서드의 전체 이름은 테스트 실패 메시지에서 확인할 수 있습니다.

## DTO Schema

Request/response DTO는 `record`를 기본으로 하고 `@Schema`로 문서화합니다.

- record 자체에 설명을 둡니다.
- 주요 필드에는 `example`을 명시하고, `description`은 [설명 작성 위치](#설명-작성-위치)를 따릅니다.
- `null`을 반환할 수 있는 필드에는 `@Schema`의 `nullable = true`를 명시합니다. `@JsonInclude(NON_NULL)` 응답에서는 이 표시로 property가 optional인지 정해집니다([응답 required](#응답-required)).
- `null`을 반환할 수 있는 객체 참조 필드에는 `@Nullable`(`org.jspecify.annotations`)을 지정합니다.

### 응답 required

응답 스키마의 `required`는 실제 직렬화 결과에 키가 항상 나오는지를 기준으로 자동 생성합니다. DTO에 `requiredMode`를 지정하지 않습니다.

- `@JsonInclude`가 없는 property는 값이 `null`이어도 키가 나오므로 required입니다. `nullable = true`이면 타입에 `null`이 포함됩니다.
- `@JsonInclude(NON_NULL)`인 property는 nullable로 표시되어 있으면(`nullable = true` 또는 객체 참조의 `@Nullable`) optional이고 타입에서 `null`이 빠집니다. `nullable` 표시가 없으면 `null`이 되지 않는 것으로 보고 required로 선언하므로, 표시가 빠지면 스펙이 실제 응답과 달라집니다.
- `@JsonInclude(NON_EMPTY)`인 컬렉션·맵·문자열 property는 optional입니다.
- 그 밖의 `@JsonInclude` 값이나 요청과 응답이 함께 쓰는 스키마가 있으면 문서 생성이 실패합니다.
- 요청 스키마의 `required`는 검증 애너테이션으로 정해지며 이 규칙의 대상이 아닙니다.

구현은 `ResponseRequiredModelResolver`와 `ResponseRequiredCustomizer`를 참고합니다.

`OpenApiActualResponseContractTest`는 nullable 컬럼을 비운 데이터로 일부 조회 응답을 스펙과 대조합니다. 새 `NON_NULL` 응답 DTO를 조회 엔드포인트로 내보내면 이 테스트에 엔드포인트를 추가하고, 대조하지 않는 DTO의 nullable 표시 누락은 리뷰에서 확인합니다.

### 값 집합이 정해진 필드

요청 필드는 [값 집합](../rules/persistence.md#값-집합check-제약과-enum) 규칙에 따라 도메인 enum 타입으로 받습니다.
응답의 문자열 필드가 CHECK 제약과 연결된 도메인 enum의 값을 그대로 반환하면 `@Schema(implementation = <도메인 enum>.class)`를,
목록 필드에는 `@ArraySchema(schema = @Schema(implementation = ...))`를 지정해 스키마에 enum을 생성합니다.
`allowableValues`로 값 목록을 직접 쓰지 않습니다.
엔드포인트마다 응답 값이 하나로 고정된 필드는 도메인 enum 전체 대신 `@Schema(_const = "...")`로 그 값을 선언합니다.
const 값은 그 필드를 저장하는 컬럼의 CHECK 제약과 연결된 저장 값 중 하나여야 하며, `OpenApiEnumSchemaTest`에 필드와 컬럼을 함께 등록합니다.

요청과 응답의 모든 스키마 속성은 다음을 따릅니다.

- 요청·응답 본문의 enum 값은 CHECK 제약과 연결된 저장 값과 같아야 합니다. 저장 값을 `name()`이 아닌 접근자로 만드는
  enum은 `@JsonValue`가 없으면 상수 이름이 생성됩니다.
- 스키마 타입에 `null`이 포함되는 속성에는 enum을 선언하지 않습니다. OpenAPI 3.1에서는 enum에 `null`이 없으면 `null`이
  스키마 위반이 됩니다. `@JsonInclude(NON_NULL)`로 생략되는 응답 property는 타입에서 `null`이 빠지므로 해당하지 않습니다.
- enum을 선언한 속성의 설명에는 값 목록을 쓰지 않습니다. 값마다 의미가 달라 설명이 필요한 경우에만 값을 언급합니다.

`OpenApiEnumSchemaTest`가 스냅샷에서 위 규칙을 검사하며, 저장 값이 아닌 enum과 값마다 의미를 설명하는 속성은 테스트의
예외 목록에 사유와 함께 등록합니다. enum을 선언해야 할 필드가 누락되었는지는 리뷰에서 확인합니다.

### 스키마 이름 충돌

서로 다른 DTO가 같은 스키마 이름을 사용하면 springdoc이 하나의 스키마로 합칠 수 있습니다.
충돌할 때는 `@Schema(name = "...")`으로 고유한 이름을 지정하고 기존 클라이언트에 미치는
영향을 확인합니다. 스냅샷 일치 테스트만으로는 생성된 문서와 실제 DTO의 불일치를 보장할 수 없습니다.

`OpenApiSchemaNameTest`는 main 소스의 `@Schema` 타입과 `.dto.` 패키지의 record를 검사합니다.
API에 노출되지 않는 `@Schema` 타입도 검사하며, `.dto.` 밖에 있고 `@Schema`가 없는 모델은
검사하지 않습니다. 그런 모델을 추가할 때는 이름 충돌 여부를 별도로 확인합니다.

### Property 이름(snake_case)

런타임 wire format은 `app`의 `application.yml`에 있는
`spring.jackson.property-naming-strategy: SNAKE_CASE` 전역 설정으로 적용합니다. DTO별
`@JsonNaming`은 두지 않습니다. 스키마를 만드는 swagger-core는 Jackson 2를 사용하며 이 전역
설정을 공유하지 않으므로, `ModelResolver`에도 같은 네이밍 전략을 별도로 적용합니다.

- `app`이 등록하는 `ModelResolver` 빈이 swagger-core의 Jackson 2 ObjectMapper에 snake_case 전략을
  걸어 스키마 property를 전역 snake_case로 생성합니다. DTO에는 별도 애노테이션을 추가하지 않습니다.
- 특정 필드만 다른 이름이 필요하면 Jackson 2 `@JsonProperty`로 override합니다.
- 모든 스키마 property가 snake_case인지 통합 테스트로 검증합니다.

## API Version Header

제품 API는 `API-Version` request header를 문서화하며 초기 버전은 `1`입니다.
MCP/OAuth protocol과 well-known은 [API 버저닝의 예외](api-versioning.md#외부-표준-protocol-예외)를 따릅니다.

springdoc이 Spring MVC API versioning 설정과 handler의 `version` mapping을 읽어 문자열 header schema를
자동 생성합니다. `@Operation.parameters`에 `API-Version`을 다시 선언하면 자동 생성된 parameter와 중복되므로
직접 선언하지 않습니다.

## 스냅샷 고정

`/api/v3/api-docs`에서 생성한 OpenAPI 문서를 `docs/spec/openapi.json`에 저장하고 커밋합니다. 스냅샷은 서버 코드에서 생성한 OpenAPI 문서의 커밋본입니다. `test` 프로필로 생성하므로 운영 환경에 등록되지 않는 dev 전용 엔드포인트도 포함됩니다.

`OpenApiSnapshotTest`가 커밋본과 실제 문서를 대조하고 다르면 실패합니다. CI는 `test`를 돌리므로
스냅샷을 갱신하지 않으면 계약 변경이 머지되지 않습니다.

갱신은 명시적인 행위입니다. 테스트는 비교만 하고, 파일을 쓰는 것은 갱신 task 하나뿐입니다.

```bash
./gradlew updateOpenApiSnapshot
```

갱신 후에는 `git diff docs/spec/openapi.json`으로 바뀐 계약이 의도한 것인지 확인하고 PR에 포함합니다.

계약을 건드리는 PR이 동시에 열려 있으면 스냅샷에서 충돌이 납니다. JSON을 손으로 풀지 말고 rebase 후
갱신 task를 다시 돌립니다.

```bash
git rebase origin/develop
./gradlew updateOpenApiSnapshot
```

스냅샷 생성·비교는 같은 정규화를 사용합니다. 객체 키와 루트 `tags`만 정렬하고 의미 있는 배열
순서는 유지하며, 환경별 `servers`는 제외합니다. 구현은
[OpenApiSnapshotTest](../../app/src/test/java/works/momens/server/support/openapi/OpenApiSnapshotTest.java)을 참고합니다.

### 유지하는 이유

스냅샷을 유지하는 이유는 두 가지입니다.

첫째, 계약 변경이 PR의 변경 파일 목록과 diff에 남습니다. 리뷰어는 diff를 보고 변경 사항이 기존 클라이언트와 호환되는지 판단할 수 있습니다. `.gitattributes`에서 스냅샷을 생성 파일로 지정했기 때문에 GitHub에서는 diff가 접힌 상태로 표시됩니다. 내용을 확인할 때는 diff를 펼쳐야 합니다.

둘째, 서버를 실행하지 않아도 `git show`로 원하는 시점의 계약을 확인할 수 있습니다. prod 환경에서는 `/api/v3/api-docs`를 제공하지 않으며, dev 환경의 문서는 develop에 배포된 시점의 계약만 보여 줍니다. prod 계약은 `main` 브랜치의 스냅샷에서 확인합니다. 계약 변경 알림 워크플로는 PR의 base와 head에서 스냅샷을 읽어 비교합니다.

### 사용처

스냅샷 파일을 읽는 코드는 다음과 같습니다.

- `OpenApiSnapshot`: 스냅샷을 사용하는 테스트는 모두 이 클래스를 통해 파일을 읽습니다. 스냅샷 대신 실행 중인 OpenAPI 문서를 읽도록 변경하면 해당 테스트에 Spring 컨텍스트와 PostgreSQL 컨테이너가 필요하게 됩니다.
- `.github/workflows/openapi-change-notification.yml`: 머지된 PR의 base와 head에서 `git show`로 스냅샷을 읽습니다.
- `app/build.gradle`: 테스트에 스냅샷 경로를 전달하고, `updateOpenApiSnapshot` 태스크로 스냅샷을 생성합니다.

스냅샷 경로를 명시한 설정은 다음과 같습니다.

- 계약 변경 알림 워크플로의 `paths` 필터
- `.gitattributes`의 생성 파일 지정

## 구현 체크리스트

- controller docs interface를 둘지 먼저 결정합니다.
- 성공 응답은 실제 DTO shape 그대로 문서화합니다.
- 주요 실패 응답은 `@ApiException`으로 선언합니다.
- 호출 경로에서 도달하는 도메인 에러 코드를 `codes`에 모두 지정하고 `ApiExceptionConsistencyTest`가 통과하는지 확인합니다.
- 모든 엔드포인트에 `operationId`를 명시하고 [operationId](#operationid) 절의 명명 규칙을 따릅니다.
- 제품 API는 `API-Version` header를 문서화하고 외부 표준 protocol 예외를 지킵니다.
- controller docs에 `API-Version` parameter를 직접 중복 선언하지 않습니다.
- 경로는 [API 버저닝](api-versioning.md)의 제품 API·외부 표준 protocol 규칙을 따릅니다.
- 계약을 바꿨으면 `./gradlew updateOpenApiSnapshot`으로 스냅샷을 갱신하고 diff를 PR에 포함합니다.
