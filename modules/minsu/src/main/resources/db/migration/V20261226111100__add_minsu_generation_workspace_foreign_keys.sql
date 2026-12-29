-- 워크스페이스를 삭제하면 함께 지우고, 삭제된 뒤 늦게 들어오는 쓰기를 거부합니다(MOM-1478).
ALTER TABLE minsu_task_draft_generations
    ADD CONSTRAINT minsu_task_draft_generations_workspace_id_fkey
    FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE;
ALTER TABLE minsu_signal_digest_generations
    ADD CONSTRAINT minsu_signal_digest_generations_workspace_id_fkey
    FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE;
