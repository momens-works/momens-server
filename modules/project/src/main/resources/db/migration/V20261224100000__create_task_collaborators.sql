-- 태스크의 협업자를 저장하는 테이블입니다(MOM-1444). 협업자는 담당자와 같은 표시용 값이며 담당자·만든 사람과
-- 따로 저장합니다. 행은 추가하거나 삭제하는 방식으로 관리하므로 `updated_at` 컬럼은 두지 않습니다.
CREATE TABLE task_collaborators (
    task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (task_id, user_id)
);
