-- 워크스페이스를 삭제하면 함께 지우고, 삭제된 뒤 늦게 들어오는 쓰기를 거부합니다(MOM-1478).
ALTER TABLE signals
    ADD CONSTRAINT signals_workspace_id_fkey
    FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE;
ALTER TABLE signal_actions
    ADD CONSTRAINT signal_actions_workspace_id_fkey
    FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE;
ALTER TABLE signal_evidence
    ADD CONSTRAINT signal_evidence_workspace_id_fkey
    FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE;
ALTER TABLE signal_digests
    ADD CONSTRAINT signal_digests_workspace_id_fkey
    FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE;
