-- 탈퇴한 사용자는 다른 기록이 참조하므로 행을 남기고 개인정보만 지웁니다(MOM-1492).
ALTER TABLE users ADD COLUMN deleted_at TIMESTAMPTZ;
ALTER TABLE users ALTER COLUMN email DROP NOT NULL;
ALTER TABLE users ALTER COLUMN name DROP NOT NULL;

-- 탈퇴하지 않은 사용자의 이름과 이메일은 계속 필수이고, 탈퇴한 사용자에게는 개인정보가 남을 수 없습니다.
ALTER TABLE users ADD CONSTRAINT users_personal_data_matches_deletion CHECK (
    CASE WHEN deleted_at IS NULL
        THEN email IS NOT NULL AND name IS NOT NULL
        ELSE email IS NULL AND name IS NULL AND avatar_url IS NULL AND job_role IS NULL
            AND mobile_onboarding_completed_at IS NULL
    END
);
