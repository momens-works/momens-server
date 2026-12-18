-- MOM-0936: worker가 Signal을 생성할 때 signals와 signal_evidence에 씁니다(ADR-0007, ADR-0011).
-- 삭제는 서버가 deleted_at으로 처리하므로 DELETE는 부여하지 않습니다.
-- Testcontainers처럼 postgres 계정이 없는 환경에서는 권한 부여를 생략합니다.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'postgres') THEN
        GRANT SELECT, INSERT, UPDATE ON signals TO postgres;
        GRANT SELECT, INSERT, UPDATE ON signal_evidence TO postgres;
    END IF;
END;
$$;

-- id는 worker가 앱에서 생성합니다. 기본값은 안전망입니다.
ALTER TABLE signals ALTER COLUMN id SET DEFAULT uuid_generate_v4();
