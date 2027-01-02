-- 인증번호는 해시만 저장하며 원문은 보관하지 않습니다.
-- invitation_token_hash는 발송 횟수와 입력 실패 횟수가 현재 초대 링크에 대한 기록인지 구분하는 데 사용합니다.
CREATE TABLE workspace_invitation_verifications (
    id UUID PRIMARY KEY,
    invitation_id UUID NOT NULL UNIQUE REFERENCES workspace_invitations(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id),
    invitation_token_hash TEXT NOT NULL,
    code_hash TEXT NOT NULL,
    sent_count INTEGER NOT NULL CHECK (sent_count >= 0),
    failed_count INTEGER NOT NULL CHECK (failed_count >= 0),
    expires_at TIMESTAMPTZ NOT NULL,
    resend_available_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
