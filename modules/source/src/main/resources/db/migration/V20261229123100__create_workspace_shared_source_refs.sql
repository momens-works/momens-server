-- 검색과 시그널 조회가 worker의 비동기 철회 처리를 기다리지 않고 현재 권한을 적용한다.
-- 시그널은 새 연결의 승인 전에 발생한 자료에서 생성하지 않는 worker의 규칙도 적용한다.
CREATE VIEW workspace_shared_source_refs AS
SELECT r.id, r.workspace_id,
       CASE WHEN c.connected_at IS NULL
                 OR coalesce(r.source_updated_at, r.source_created_at, r.created_at) >= c.connected_at
            THEN c.metadata->>'signal_project_id' END AS signal_project_id
FROM source_refs r
LEFT JOIN source_connections c
       ON c.id = r.source_connection_id AND c.workspace_id = r.workspace_id AND c.source_type = r.source_type
WHERE r.deleted_at IS NULL AND r.visibility IN ('PUBLIC', 'WORKSPACE')
  AND (
    (r.source_connection_id IS NULL
     AND (r.source_type IN ('MOMENS_TASK', 'MOMENS_INTERNAL') OR r.source_object_type = 'link'))
    OR (
      c.status = 'ACTIVE' AND c.metadata @> '{"share_with_workspace":true}'::jsonb
      AND (c.source_type <> 'GITHUB'
           OR lower(nullif(c.metadata->>'repository', '')) = lower(r.metadata->'repository'->>'full_name'))
      AND (c.source_type <> 'FIGMA' OR (
        jsonb_typeof(r.metadata->'file_key') = 'string'
        AND r.metadata->>'file_key' <> ''
        AND c.metadata->'file_keys' @> jsonb_build_array(r.metadata->>'file_key')
      ))
    )
  );
