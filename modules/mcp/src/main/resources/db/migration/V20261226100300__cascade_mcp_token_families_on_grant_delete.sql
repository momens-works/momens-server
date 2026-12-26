-- 워크스페이스를 삭제하면 mcp_grants와 함께 token family도 지워지게 합니다(MOM-1478).
ALTER TABLE mcp_token_families
    DROP CONSTRAINT mcp_token_families_grant_id_fkey,
    ADD CONSTRAINT mcp_token_families_grant_id_fkey
        FOREIGN KEY (grant_id) REFERENCES mcp_grants(id) ON DELETE CASCADE;
