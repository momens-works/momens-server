-- Retrieval이 워크스페이스를 재구축할 때 연결의 가중치·근거·메타데이터도 읽습니다.
-- 레거시 000002_retrieval_projection.sql을 적용한 DB에는 이미 같은 타입으로 존재합니다.
ALTER TABLE entity_relations
    ADD COLUMN IF NOT EXISTS weight DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS source_ref_ids UUID[],
    ADD COLUMN IF NOT EXISTS metadata JSONB;
