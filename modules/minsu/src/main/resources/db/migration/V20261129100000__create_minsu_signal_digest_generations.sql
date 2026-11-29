CREATE TABLE minsu_signal_digest_generations (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL,
    project_id UUID NOT NULL,
    covered_from TIMESTAMPTZ NOT NULL,
    covered_to TIMESTAMPTZ NOT NULL,
    input_snapshot JSONB NOT NULL,
    summary TEXT,

    status TEXT NOT NULL CHECK (status IN ('pending', 'processing', 'completed')),
    completion_reason TEXT CHECK (completion_reason IN (
        'generated', 'retry_exhausted', 'invalid_config', 'insufficient_context',
        'deadline_exceeded')),
    input_version INT NOT NULL,
    claimed_version INT,
    attempt_count INT NOT NULL DEFAULT 0,

    claim_token UUID,
    lease_expires_at TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    UNIQUE (project_id, covered_from, covered_to),

    CONSTRAINT minsu_signal_digest_generations_range_check CHECK (covered_from < covered_to),
    CONSTRAINT minsu_signal_digest_generations_reason_check
        CHECK ((status = 'completed') = (completion_reason IS NOT NULL)),
    CONSTRAINT minsu_signal_digest_generations_summary_check
        CHECK (completion_reason IS DISTINCT FROM 'generated' OR summary IS NOT NULL),
    CONSTRAINT minsu_signal_digest_generations_claim_check
        CHECK ((status = 'processing') = (claim_token IS NOT NULL)
           AND (status = 'processing') = (lease_expires_at IS NOT NULL)
           AND (status = 'processing') = (claimed_version IS NOT NULL))
);
