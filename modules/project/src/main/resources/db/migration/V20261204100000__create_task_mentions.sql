-- task 본문과 댓글이 멘션한 사용자를 원천별로 저장하는 테이블입니다(MOM-0952).
-- 본문 안의 멘션 표기는 렌더링용 표현이고, 이 테이블은 사용자별 역방향 조회를 위한 관계입니다.
--
-- 행은 추가하거나 삭제하는 방식으로 관리하므로 `updated_at` 컬럼은 두지 않습니다. `created_at`은 현재
-- 멘션 관계가 시작된 시각입니다. task 본문은 멘션이 추가된 시각을, 댓글은 댓글 생성 시각을 기록합니다.
CREATE TABLE task_mentions (
    task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    mentioned_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (task_id, mentioned_user_id)
);

CREATE INDEX idx_task_mentions_mentioned_user_created_at
    ON task_mentions (mentioned_user_id, created_at);

-- 댓글을 소프트 삭제해도 관계는 삭제하지 않습니다. 조회할 때 부모 댓글의 `deleted_at`으로 제외합니다.
CREATE TABLE task_update_mentions (
    task_update_id UUID NOT NULL REFERENCES task_updates(id) ON DELETE CASCADE,
    mentioned_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (task_update_id, mentioned_user_id)
);

CREATE INDEX idx_task_update_mentions_mentioned_user_created_at
    ON task_update_mentions (mentioned_user_id, created_at);
