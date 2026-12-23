-- 초대를 철회한 사용자를 기록합니다. 이 컬럼을 추가하기 전에 철회한 초대는 철회한 사용자를 알 수 없으므로 NULL로 남습니다.
ALTER TABLE workspace_invitations
    ADD COLUMN revoked_by_user_id UUID REFERENCES users(id);
