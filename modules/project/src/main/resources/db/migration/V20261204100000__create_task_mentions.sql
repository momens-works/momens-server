-- task 본문과 댓글이 멘션한 사용자를 원천별로 저장하는 테이블입니다(MOM-0952). 본문 안의 표기는
-- 렌더링용이고, 이 테이블은 사용자별 역방향 조회를 위한 관계입니다. 관계 규칙은
-- docs/design/module-map.md의 project 하위 경계에 있습니다.
CREATE TABLE task_mentions (
    task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    mentioned_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (task_id, mentioned_user_id)
);

CREATE INDEX idx_task_mentions_mentioned_user_created_at
    ON task_mentions (mentioned_user_id, created_at);

CREATE TABLE task_update_mentions (
    task_update_id UUID NOT NULL REFERENCES task_updates(id) ON DELETE CASCADE,
    mentioned_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (task_update_id, mentioned_user_id)
);

CREATE INDEX idx_task_update_mentions_mentioned_user_created_at
    ON task_update_mentions (mentioned_user_id, created_at);
