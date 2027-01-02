ALTER TABLE signal_actions
    DROP CONSTRAINT signal_actions_action_type_check,
    DROP CONSTRAINT signal_actions_signal_id_key,
    ADD COLUMN restored_at TIMESTAMPTZ,
    ADD COLUMN restored_by_user_id UUID,
    ADD CONSTRAINT signal_actions_action_type_check
        CHECK (action_type IN ('convert_to_task', 'dismiss', 'link_to_task')),
    ADD CONSTRAINT signal_action_restore_pair
        CHECK ((restored_at IS NULL) = (restored_by_user_id IS NULL)),
    ADD CONSTRAINT signal_action_only_restore_dismiss
        CHECK (restored_at IS NULL OR action_type = 'dismiss');

CREATE UNIQUE INDEX signal_actions_active_signal_idx
    ON signal_actions(signal_id) WHERE restored_at IS NULL;
CREATE INDEX signal_actions_active_task_idx
    ON signal_actions(workspace_id, result_task_id)
    WHERE restored_at IS NULL AND result_task_id IS NOT NULL;
