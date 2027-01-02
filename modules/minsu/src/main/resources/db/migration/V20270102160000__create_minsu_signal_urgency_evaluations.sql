CREATE TABLE minsu_signal_urgency_evaluations (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
    signal_id UUID NOT NULL UNIQUE,
    input_snapshot JSONB NOT NULL,
    urgency TEXT CHECK (urgency IN ('high', 'medium', 'low')),

    status TEXT NOT NULL CHECK (status IN ('pending', 'processing', 'evaluated', 'failed')),
    attempt_count INT NOT NULL DEFAULT 0,
    claim_token UUID,
    lease_expires_at TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT minsu_signal_urgency_evaluations_result_check
        CHECK ((status = 'evaluated') = (urgency IS NOT NULL)),
    CONSTRAINT minsu_signal_urgency_evaluations_claim_check
        CHECK ((status = 'processing') = (claim_token IS NOT NULL)
           AND (status = 'processing') = (lease_expires_at IS NOT NULL))
);

CREATE INDEX idx_minsu_signal_urgency_evaluations_pending_next_attempt
    ON minsu_signal_urgency_evaluations (next_attempt_at) WHERE status = 'pending';

CREATE INDEX idx_minsu_signal_urgency_evaluations_expired_lease
    ON minsu_signal_urgency_evaluations (lease_expires_at) WHERE status = 'processing';
