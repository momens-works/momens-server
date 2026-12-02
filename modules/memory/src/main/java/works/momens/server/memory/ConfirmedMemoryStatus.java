package works.momens.server.memory;

/** {@code confirmed_memories.status}에 저장하는 값과 응답 값은 상수 이름이므로, 상수 이름을 바꾸면 저장 값과 응답 계약이 함께 바뀝니다. */
public enum ConfirmedMemoryStatus {
  ACTIVE,
  INVALIDATED,
  ARCHIVED,
  DELETED
}
