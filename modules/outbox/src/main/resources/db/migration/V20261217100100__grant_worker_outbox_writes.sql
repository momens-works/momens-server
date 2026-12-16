-- MOM-0936: worker가 signal.created를 outbox_events에 발행합니다(ADR-0009).
-- 서버가 만든 테이블에는 postgres(worker·retrieval 계정)의 SELECT만 기본으로 걸리므로 쓰기 권한을 부여합니다.
-- id가 BIGSERIAL이라 INSERT가 기본값을 평가할 수 있도록 sequence 권한도 함께 부여합니다.
-- Testcontainers처럼 postgres 계정이 없는 환경에서는 권한 부여를 생략합니다.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'postgres') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON outbox_events TO postgres;
        GRANT USAGE, SELECT ON SEQUENCE outbox_events_id_seq TO postgres;
    END IF;
END;
$$;
