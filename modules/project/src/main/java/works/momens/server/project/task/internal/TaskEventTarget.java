package works.momens.server.project.task.internal;

import java.util.UUID;

/** outbox 이벤트를 남길 태스크의 식별자입니다. */
record TaskEventTarget(UUID workspaceId, UUID taskId) {}
