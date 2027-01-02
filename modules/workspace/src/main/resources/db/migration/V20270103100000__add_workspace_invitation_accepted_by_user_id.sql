-- 기존에 수락된 초대는 수락한 사용자를 확인할 수 없으므로 NULL로 유지합니다.
ALTER TABLE workspace_invitations
    ADD COLUMN accepted_by_user_id UUID REFERENCES users(id);
