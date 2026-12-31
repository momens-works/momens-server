ALTER TABLE mcp_grants DROP CONSTRAINT ck_mcp_grants_scopes;
ALTER TABLE mcp_grants ADD CONSTRAINT ck_mcp_grants_scopes CHECK (
    cardinality(scopes) > 0
    AND scopes <@ ARRAY[
        'mcp:projects:read',
        'mcp:projects:write',
        'mcp:members:read',
        'mcp:milestones:read',
        'mcp:milestones:write',
        'mcp:tasks:read',
        'mcp:tasks:write'
    ]::TEXT[]
);

-- client는 등록 당시의 scope만 저장하므로, 추가하지 않으면 이미 등록된 client가 새 scope를 요청할 때 invalid_scope로 거부됩니다.
-- 승인된 연결(mcp_grants)의 scope는 바꾸지 않습니다. 사용자가 다시 동의해야 새 scope를 받습니다.
UPDATE oauth2_registered_client
SET scopes = scopes || ',mcp:projects:write'
WHERE NOT 'mcp:projects:write' = ANY (string_to_array(scopes, ','));
