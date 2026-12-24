-- 이 컬럼을 추가하기 전에 폐기된 초대는 폐기한 사용자를 알 수 없어 NULL로 남습니다.
ALTER TABLE workspace_invitations
    ADD COLUMN revoked_by_user_id UUID REFERENCES users(id);
