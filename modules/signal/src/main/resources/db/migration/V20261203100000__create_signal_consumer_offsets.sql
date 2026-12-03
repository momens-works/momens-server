-- consumer별 outbox 소비 위치를 독립적으로 관리합니다(ADR-0009, ADR-0026).
CREATE TABLE signal_consumer_offsets (
    consumer_name TEXT PRIMARY KEY,
    last_outbox_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
