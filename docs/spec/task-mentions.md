# 태스크 멘션

task 본문(`tasks.description`)과 task 댓글(`task_updates.body`, `kind=comment`)에서 워크스페이스
멤버를 멘션하는 표기와 서버의 판정 규칙입니다. FE와 서버가 함께 지키는 계약이므로 한쪽만 바꾸지
않습니다. 입력·응답 형식은 [OpenAPI 스냅샷](openapi.json)의 `createProjectTask`·`updateTask`·
`createTaskUpdate`·`mobileUpdateTask`를 따릅니다.

## 표기

```markdown
[@표시이름](momens://user/<UUID>)
```

- 사용자 식별과 멤버십 판정에는 UUID만 사용합니다. 표시 이름은 작성 시점의 스냅샷입니다.
- FE는 UUID로 현재 워크스페이스 멤버를 찾으면 현재 이름을 표시하고, 찾지 못하면 저장된 표시 이름을
  비활성 멘션으로 표시합니다.

## 판정

- CommonMark 링크 중 destination이 `momens://user/`로 시작하는 것을 멘션으로 봅니다. 링크 텍스트는
  판정에 사용하지 않으며, 참조 링크와 꺾쇠로 감싼 destination도 포함합니다.
- 자동 링크(`<momens://user/<UUID>>`)는 표시 이름이 없어 멘션이 아닙니다.
- 일반 `@이름`, 다른 destination의 링크, 이미지, HTML 태그, 코드 블록과 인라인 코드 안의 표기, 백슬래시
  이스케이프로 링크가 되지 않은 표기는 멘션이 아닙니다.
- 한 본문에서 같은 사용자를 여러 번 멘션해도 한 번 멘션한 것으로 봅니다.
- 자기 자신과 봇도 멘션할 수 있습니다. 알림 수신자에서 제외하는 판단은 멘션을 소비하는 기능이 합니다.

## 거부

웹·모바일·MCP의 task 생성·본문 수정과 댓글 생성이 같은 규칙을 따르며, 거부하면 본문과 멘션 관계를 모두
저장하지 않습니다. MCP는 [쓰기 도구의 오류 규칙](mcp-write-tools.md)대로 도구 오류로 응답합니다.

| 조건 | 응답 |
| --- | --- |
| `momens://user/` 뒤가 UUID 형식이 아닙니다(경로나 쿼리가 붙은 경우 포함). | `400 COMMON_VALIDATION_FAILED`. `details.fields[].field`는 본문을 보낸 요청 필드입니다. |
| 새로 멘션한 사용자가 워크스페이스 멤버가 아닙니다. | `404 WORKSPACE_MEMBER_NOT_FOUND` |

멤버십은 그 본문에 이미 저장된 멘션이 아닌 사용자만 검증합니다. 멘션된 사용자가 워크스페이스를 떠나도 그
멘션이 남은 본문은 계속 수정할 수 있습니다. 반면 그 멘션을 본문에서 지워 저장한 뒤 다시 넣으면 새
멘션이므로 `404`로 거부합니다.

## 테스트 벡터

판정 결과의 정본은 [테스트 벡터 파일](task-mention-vectors.json)입니다. 각 항목은 입력 Markdown과,
본문 순서대로 중복 없이 추출한 사용자 UUID(`mentions`) 또는 서버가 `400`으로 거부하는 입력 표시
(`invalid`)를 담습니다. 서버는 `MentionParserTest`가 이 파일을 직접 읽어 검증하며, FE 직렬화 테스트도
같은 파일로 검증해야 합니다. 판정 규칙을 바꾸면 이 파일을 함께 고칩니다.
