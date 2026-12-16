-- MOM-0936: worker가 Signal을 생성할 때 signals와 signal_evidence에 직접 씁니다(ADR-0007, ADR-0011).
-- 서버가 만든 테이블에는 postgres(worker·retrieval 계정)의 SELECT만 기본으로 걸리므로 쓰기 권한을 부여합니다.
-- Testcontainers처럼 postgres 계정이 없는 환경에서는 권한 부여를 생략합니다.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'postgres') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON signals TO postgres;
        GRANT SELECT, INSERT, UPDATE, DELETE ON signal_evidence TO postgres;
    END IF;
END;
$$;

-- id는 worker가 앱에서 생성합니다. 기본값은 생성이 빠진 INSERT를 위한 안전망입니다.
ALTER TABLE signals ALTER COLUMN id SET DEFAULT uuid_generate_v4();
