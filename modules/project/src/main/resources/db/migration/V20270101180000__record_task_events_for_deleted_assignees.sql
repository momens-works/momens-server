-- 탈퇴할 때 task.updated를 남기기 전에 탈퇴한 사용자의 태스크를 처리합니다(MOM-1521).
-- worker가 이 이벤트를 받아 검색용 사본에서 담당자 이름을 지웁니다.
INSERT INTO outbox_events
    (issued_by, workspace_id, aggregate_type, aggregate_id, event_type, payload, idempotency_key)
SELECT 'api-server', t.workspace_id, 'task', t.id::text, 'task.updated', '{}'::jsonb,
       'task.updated:' || t.id || ':' || gen_random_uuid()
FROM tasks t
JOIN users u ON u.id = t.assignee_id
WHERE u.deleted_at IS NOT NULL
  AND t.deleted_at IS NULL;
