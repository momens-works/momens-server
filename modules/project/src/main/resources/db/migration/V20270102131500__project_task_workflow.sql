CREATE TABLE project_task_states (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    color TEXT NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('backlog', 'todo', 'in_progress', 'done', 'cancelled')),
    position INTEGER NOT NULL,
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (id, project_id, status)
);
CREATE UNIQUE INDEX project_task_state_name ON project_task_states(project_id, lower(name));
CREATE UNIQUE INDEX project_task_state_default ON project_task_states(project_id) WHERE is_default;

CREATE FUNCTION initialize_project_task_states(project UUID) RETURNS void LANGUAGE SQL AS $$
    INSERT INTO project_task_states(project_id, name, color, status, position, is_default)
    VALUES (project, 'Backlog', '#646975', 'backlog', 0, true),
           (project, 'Todo', '#5c6370', 'todo', 0, false),
           (project, 'In Progress', '#ef9b0a', 'in_progress', 0, false),
           (project, 'Done', '#20a16c', 'done', 0, false),
           (project, 'Cancelled', '#9296a0', 'cancelled', 0, false);
$$;

CREATE FUNCTION seed_new_project_task_states() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM initialize_project_task_states(NEW.id);
    RETURN NEW;
END;
$$;
CREATE TRIGGER seed_new_project_task_states AFTER INSERT ON projects
FOR EACH ROW EXECUTE FUNCTION seed_new_project_task_states();
SELECT initialize_project_task_states(id) FROM projects;

ALTER TABLE tasks
    ADD COLUMN state_id UUID,
    ADD COLUMN start_date DATE,
    ADD CONSTRAINT task_schedule CHECK (start_date <= due_date),
    ADD CONSTRAINT task_project_state FOREIGN KEY (state_id, project_id, status)
        REFERENCES project_task_states(id, project_id, status) ON DELETE SET NULL (state_id);

UPDATE tasks t SET state_id = s.id
FROM project_task_states s WHERE s.project_id = t.project_id AND s.status = t.status;

-- 상태 그룹만 지정하는 이전 버전의 쓰기도 같은 프로젝트의 상태에 연결합니다.
CREATE FUNCTION resolve_task_state_from_status() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.state_id IS NULL OR
       (TG_OP = 'UPDATE' AND NEW.state_id = OLD.state_id
        AND (NEW.status <> OLD.status OR NEW.project_id <> OLD.project_id)) THEN
        SELECT id INTO NEW.state_id
        FROM project_task_states
        WHERE project_id = NEW.project_id AND status = NEW.status
        ORDER BY is_default DESC, position, id
        LIMIT 1;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER resolve_task_state_from_status
BEFORE INSERT OR UPDATE OF status, project_id ON tasks
FOR EACH ROW EXECUTE FUNCTION resolve_task_state_from_status();

CREATE TABLE project_labels (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    color TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE UNIQUE INDEX project_label_name ON project_labels(project_id, lower(name));

CREATE TABLE task_labels (
    task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    label_id UUID NOT NULL REFERENCES project_labels(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (task_id, label_id)
);
