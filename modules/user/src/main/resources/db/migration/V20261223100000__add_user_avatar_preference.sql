-- 프로필에 사진과 이니셜 중 무엇을 표시할지 사용자가 고른 값을 저장합니다(MOM-1377). 고르지 않은 사용자는 사진을 표시합니다.
ALTER TABLE users
    ADD COLUMN avatar_preference TEXT NOT NULL DEFAULT 'photo'
        CHECK (avatar_preference IN ('photo', 'initials'));
