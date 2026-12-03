# 서버 명세

서버가 외부와 맺는 계약을 정리합니다.

| 문서 | 내용 |
| --- | --- |
| [API 버저닝](api-versioning.md) | Spring API versioning 적용 대상, 버전 전달 방식, breaking change 기준 |
| [OpenAPI](openapi.md) | Swagger/OpenAPI 문서화 방식, 성공/실패 예시, controller docs interface 규칙, 스냅샷 고정 |
| [OpenAPI 스냅샷](openapi.json) | `/api/v3/api-docs` 커밋본. 직접 편집하지 않고 `./gradlew updateOpenApiSnapshot`으로 갱신합니다 |
| [API 응답과 에러 코드](api-response-error-codes.md) | 성공 응답 형식, 에러 body, 에러 코드 네이밍, HTTP status 사용 기준, 에러 코드 확인 위치 |
| [모바일 API 명세](mobile-api.md) | 모바일 호출 흐름·상태·재시도·앱 연동 의미 (필드 형식은 OpenAPI 참조) |
| [MCP 목록과 태스크 활동 읽기 도구](mcp-task-list.md) | 목록 필터·페이지 이동·응답 크기와 활동 조회 계약 |
| [MCP 쓰기 도구](mcp-write-tools.md) | 쓰기 도구 6개의 scope·참조·필드 삭제·재시도 계약과 운영 전제 |
| [MCP 연결 조회·폐기 웹 API](mcp-grants.md) | H035·H036, 사용자 권한·응답·사용 시각 계약 |
| [태스크 멘션](task-mentions.md) | task 본문·댓글의 멘션 표기와 판정·거부 규칙 (FE·서버 공동 계약) |
| [태스크 멘션 테스트 벡터](task-mention-vectors.json) | 멘션 판정 입력과 기대 결과. FE·서버 테스트가 함께 읽는 정본입니다 |
| [Blocker 쓰기와 outbox](blocker-write.md) | H066·H074·H075 HTTP 계약, 삭제 후 ID 기반 projection과 worker 소비 계약 |
