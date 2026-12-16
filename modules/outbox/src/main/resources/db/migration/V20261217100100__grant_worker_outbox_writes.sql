-- MOM-0936: worker가 signal.created를 outbox_events에 발행합니다(ADR-0009).
-- append-only 로그라 INSERT만 부여합니다. consumer가 watermark로 쓰는 id와 safety lag 기준인 created_at은
-- DB 기본값으로만 정해지도록 두 컬럼을 INSERT 권한에서 뺍니다.
-- Testcontainers처럼 postgres 계정이 없는 환경에서는 권한 부여를 생략합니다.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'postgres') THEN
        GRANT SELECT ON outbox_events TO postgres;
        GRANT INSERT (issued_by, workspace_id, aggregate_type, aggregate_id, event_type, payload, idempotency_key)
            ON outbox_events TO postgres;
        GRANT USAGE, SELECT ON SEQUENCE outbox_events_id_seq TO postgres;
    END IF;
END;
$$;
