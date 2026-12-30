-- 두 컬럼은 탈퇴한 사용자의 토큰에만 값이 있습니다.
ALTER TABLE apple_refresh_tokens
    ADD COLUMN revocation_requested_at TIMESTAMPTZ,
    ADD COLUMN next_revocation_at TIMESTAMPTZ;
