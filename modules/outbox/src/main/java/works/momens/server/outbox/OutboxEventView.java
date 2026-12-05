package works.momens.server.outbox;

import java.time.Instant;
import java.util.UUID;

/**
 * consumer가 읽는 outbox event 한 건의 조회 결과.
 *
 * <p>payload는 ID 중심의 작은 데이터라(ADR-0008) consumer가 필요한 본문은 {@code aggregateId}로 DB에서 hydrate한다. 이벤트
 * 소비에 필요한 정보만 제공하며, 현재 소비 계약에서 요구하지 않는 payload는 포함하지 않습니다.
 */
public record OutboxEventView(
    long id,
    UUID workspaceId,
    String aggregateType,
    String aggregateId,
    String eventType,
    Instant createdAt) {}
