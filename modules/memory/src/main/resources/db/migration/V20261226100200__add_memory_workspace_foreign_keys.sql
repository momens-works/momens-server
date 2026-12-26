-- 워크스페이스를 삭제하면 함께 지우고, 삭제된 뒤 늦게 들어오는 쓰기를 거부합니다(MOM-1478).
-- 이미 없는 워크스페이스를 가리키는 행이 있어도 적용되도록 기존 행은 검사하지 않습니다(NOT VALID).
-- 레거시 000003_memory.sql로 만든 테이블에는 같은 외래 키가 있으므로 건너뜁니다.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
         WHERE conname = 'memory_candidates_workspace_id_fkey'
           AND conrelid = 'memory_candidates'::regclass
    ) THEN
        ALTER TABLE memory_candidates
            ADD CONSTRAINT memory_candidates_workspace_id_fkey
            FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE NOT VALID;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
         WHERE conname = 'confirmed_memories_workspace_id_fkey'
           AND conrelid = 'confirmed_memories'::regclass
    ) THEN
        ALTER TABLE confirmed_memories
            ADD CONSTRAINT confirmed_memories_workspace_id_fkey
            FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE NOT VALID;
    END IF;
END $$;
