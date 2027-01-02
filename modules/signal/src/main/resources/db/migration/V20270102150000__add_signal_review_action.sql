ALTER TABLE signal_actions
    DROP CONSTRAINT signal_actions_action_type_check,
    ADD CONSTRAINT signal_actions_action_type_check
        CHECK (action_type IN ('convert_to_task', 'dismiss', 'review'));
