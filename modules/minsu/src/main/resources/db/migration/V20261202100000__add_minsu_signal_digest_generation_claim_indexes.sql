CREATE INDEX idx_minsu_signal_digest_generations_pending_next_attempt
    ON minsu_signal_digest_generations (next_attempt_at) WHERE status = 'pending';

CREATE INDEX idx_minsu_signal_digest_generations_expired_lease
    ON minsu_signal_digest_generations (lease_expires_at) WHERE status = 'processing';
