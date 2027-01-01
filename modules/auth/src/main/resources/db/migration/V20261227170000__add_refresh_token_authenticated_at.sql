-- `authenticated_at`을 지정하지 않아도 토큰을 저장할 수 있도록 기본값을 설정합니다. 이 경우 최초 로그인 시각 대신 토큰 발급 시각이 저장됩니다(MOM-1485).
ALTER TABLE refresh_tokens
    ADD COLUMN authenticated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();
