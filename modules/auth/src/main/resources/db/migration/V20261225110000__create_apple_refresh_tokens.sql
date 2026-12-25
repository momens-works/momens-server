CREATE TABLE apple_refresh_tokens (
    user_id UUID PRIMARY KEY,
    refresh_token_enc BYTEA NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
