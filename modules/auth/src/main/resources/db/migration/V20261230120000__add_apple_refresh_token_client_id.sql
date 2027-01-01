-- Apple refresh token을 폐기하려면 발급에 사용한 클라이언트 식별자가 필요하므로 각 클라이언트의 토큰을 독립적으로 관리합니다. 기존 토큰은 모두 iOS 앱에서 발급받았으므로 Bundle ID를 발급 당시의 클라이언트 식별자로 사용합니다(MOM-1484).
ALTER TABLE apple_refresh_tokens
    ADD COLUMN client_id TEXT NOT NULL DEFAULT 'com.momens.momens-ios';
ALTER TABLE apple_refresh_tokens
    ALTER COLUMN client_id DROP DEFAULT,
    DROP CONSTRAINT apple_refresh_tokens_pkey,
    ADD CONSTRAINT apple_refresh_tokens_pkey PRIMARY KEY (user_id, client_id);
