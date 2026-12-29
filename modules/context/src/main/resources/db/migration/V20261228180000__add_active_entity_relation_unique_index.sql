-- 같은 연결을 동시에 만들어도 활성 행이 하나만 남게 합니다(MOM-1467).
--
-- 중복을 정리한 뒤 인덱스를 만들기 전에 새 중복이 저장되지 않도록 쓰기를 막습니다. 조회는 막지 않습니다.
LOCK TABLE entity_relations IN SHARE ROW EXCLUSIVE MODE;

-- 연결 목록은 생성 시각 내림차순으로 표시하므로, 가장 최근 행을 남겨 표시 순서를 유지합니다.
UPDATE entity_relations AS relation
SET deleted_at = NOW(), updated_at = NOW()
FROM (
    SELECT id,
           ROW_NUMBER() OVER (
               PARTITION BY workspace_id, from_entity_type, from_entity_id, relation_type,
                            to_entity_type, to_entity_id
               ORDER BY created_at DESC, id DESC
           ) AS position
    FROM entity_relations
    WHERE deleted_at IS NULL
) AS ranked
WHERE relation.id = ranked.id AND ranked.position > 1;

CREATE UNIQUE INDEX uq_entity_relations_active
    ON entity_relations(workspace_id, from_entity_type, from_entity_id, relation_type,
                        to_entity_type, to_entity_id)
    WHERE deleted_at IS NULL;
