package works.momens.server.signal.query;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.project.task.TaskErrorCode;
import works.momens.server.project.task.TaskReader;
import works.momens.server.project.task.TaskSnapshot;
import works.momens.server.signal.SignalErrorCode;
import works.momens.server.signal.SignalInbox;
import works.momens.server.signal.SignalListService;
import works.momens.server.source.LegacySourceRefDetail;
import works.momens.server.source.SourceConnectionReader;
import works.momens.server.source.SourceConnectionStatus;
import works.momens.server.source.SourceRefReader;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class SignalInboxImpl implements SignalInbox {
  private final SignalRepository signals;
  private final SignalEvidenceRepository evidence;
  private final JdbcClient jdbc;
  private final TaskReader tasks;
  private final ProjectReader projects;
  private final WorkspaceMembershipReader memberships;
  private final SourceRefReader refs;
  private final SourceConnectionReader connections;

  @Override
  public WebSignalPage list(
      UUID projectId, UUID userId, String state, String q, String cursor, int limit) {
    UUID workspaceId =
        projects
            .workspaceIdOf(projectId)
            .orElseThrow(() ->
                new BusinessException(
                    ProjectErrorCode.PROJECT_NOT_FOUND,
                    Map.of("project_id", projectId.toString())));
    authorize(workspaceId, userId);
    boolean processed =
        switch (state) {
          case "processed" -> true;
          case "pending" -> false;
          default -> throw FieldValidationException.forField("state");
        };
    if (limit < 1) throw FieldValidationException.forField("limit");
    int size = Math.min(limit, SignalListService.MAX_PAGE_SIZE);
    SignalCursor after = SignalCursor.decode(cursor);
    String filter = q.strip();
    var counts =
        jdbc.sql(
                """
                SELECT count(*) FILTER (WHERE a.id IS NULL) pending, count(a.id) processed
                FROM signals s LEFT JOIN signal_actions a ON a.signal_id = s.id AND a.restored_at IS NULL
                WHERE s.workspace_id = ? AND s.project_id = ? AND s.deleted_at IS NULL
                AND strpos(lower(s.title),lower(?)) > 0
                """)
            .params(workspaceId, projectId, filter)
            .query((rs, i) -> new long[] {rs.getLong("pending"), rs.getLong("processed")})
            .single();
    List<Signal> rows =
        signals.inbox(
            workspaceId,
            projectId,
            processed,
            filter,
            after == null ? null : after.createdAt(),
            after == null ? null : after.id(),
            size + 1);
    List<Signal> page = rows.subList(0, Math.min(size, rows.size()));
    return new WebSignalPage(
        assemble(workspaceId, projectId, page),
        counts[0],
        counts[1],
        rows.size() > size ? SignalCursor.encode(page.getLast()) : null);
  }

  @Override
  public WebSignal detail(UUID signalId, UUID userId) {
    Signal signal =
        signals
            .findByIdAndDeletedAtIsNull(signalId)
            .orElseThrow(() ->
                new BusinessException(
                    SignalErrorCode.SIGNAL_NOT_FOUND, Map.of("signal_id", signalId.toString())));
    authorize(signal.getWorkspaceId(), userId);
    return assemble(signal.getWorkspaceId(), signal.getProjectId(), List.of(signal)).getFirst();
  }

  @Override
  public WebSignalPage forTask(UUID taskId, UUID userId) {
    var task =
        tasks
            .findScope(taskId)
            .orElseThrow(() ->
                new BusinessException(
                    TaskErrorCode.TASK_NOT_FOUND, Map.of("task_id", taskId.toString())));
    authorize(task.workspaceId(), userId);
    List<Signal> matches = signals.forTask(task.workspaceId(), task.projectId(), taskId);
    return new WebSignalPage(
        assemble(task.workspaceId(), task.projectId(), matches), 0, matches.size(), null);
  }

  @Override
  public Map<UUID, Long> counts(UUID workspaceId, Collection<UUID> taskIds) {
    if (taskIds.isEmpty()) return Map.of();
    return jdbc
        .sql(
            """
            SELECT a.result_task_id, count(*) AS linked
            FROM signal_actions a JOIN signals s ON s.id = a.signal_id AND s.workspace_id = a.workspace_id
            WHERE a.workspace_id = :workspace AND a.result_task_id IN (:tasks)
              AND a.restored_at IS NULL AND s.deleted_at IS NULL
            GROUP BY a.result_task_id
            """)
        .param("workspace", workspaceId)
        .param("tasks", taskIds)
        .query(
            (rs, i) -> Map.entry(rs.getObject("result_task_id", UUID.class), rs.getLong("linked")))
        .list()
        .stream()
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  private void authorize(UUID workspaceId, UUID userId) {
    if (memberships.roleOf(workspaceId, userId).isEmpty()) {
      throw new BusinessException(CommonErrorCode.AUTH_FORBIDDEN);
    }
  }

  private List<WebSignal> assemble(UUID workspaceId, UUID projectId, List<Signal> rows) {
    if (rows.isEmpty()) return List.of();
    var ids = rows.stream().map(Signal::getId).toList();
    var grouped = evidenceBySignal(workspaceId, ids);
    var bySignal = actionsBySignal(workspaceId, projectId, ids);
    return rows.stream()
        .map(s ->
            new WebSignal(
                s.getId(),
                s.getProjectId(),
                s.getType(),
                s.getTitle(),
                s.getDescription(),
                s.getImpact(),
                s.getMinsuSuggestion(),
                s.getOccurredAt(),
                s.getCreatedAt(),
                grouped.getOrDefault(s.getId(), List.of()),
                bySignal.get(s.getId())))
        .toList();
  }

  private Map<UUID, List<WebSignalEvidence>> evidenceBySignal(UUID workspaceId, List<UUID> ids) {
    var links = evidence.findBySignalIdInOrderBySortOrderAscSourceRefIdAsc(ids);
    var sources =
        refs
            .findLegacyDetailsByIds(
                workspaceId, links.stream().map(SignalEvidence::getSourceRefId).toList())
            .stream()
            .filter(ref ->
                "WORKSPACE".equalsIgnoreCase(ref.visibility()) && ref.permissionKey() == null)
            .collect(Collectors.toMap(LegacySourceRefDetail::id, Function.identity()));
    var inactive =
        sources.isEmpty()
            ? List.<String>of()
            : connections.listDetailsByWorkspaceId(workspaceId).stream()
                .filter(c -> !SourceConnectionStatus.ACTIVE.name().equalsIgnoreCase(c.status()))
                .map(c -> c.sourceType())
                .toList();
    return links.stream()
        .filter(link -> sources.containsKey(link.getSourceRefId()))
        .collect(
            Collectors.groupingBy(
                SignalEvidence::getSignalId,
                Collectors.mapping(
                    link -> {
                      var ref = sources.get(link.getSourceRefId());
                      boolean hidden =
                          inactive.stream().anyMatch(ref.sourceType()::equalsIgnoreCase);
                      return new WebSignalEvidence(
                          ref.sourceType(),
                          ref.id(),
                          hidden ? null : ref.sourceUrl(),
                          ref.sourceCreatedAt(),
                          link.getTarget(),
                          link.getChange(),
                          link.getImpact());
                    },
                    Collectors.toList())));
  }

  private Map<UUID, WebSignalAction> actionsBySignal(
      UUID workspaceId, UUID projectId, List<UUID> ids) {
    var bySignal = new HashMap<UUID, WebSignalAction>();
    var actions =
        jdbc.sql(
                """
                SELECT signal_id, id, action_type, processed_by_user_id, processed_at, result_task_id
                FROM signal_actions
                WHERE workspace_id = :workspace AND signal_id IN (:ids) AND restored_at IS NULL
                """)
            .param("workspace", workspaceId)
            .param("ids", ids)
            .query((rs, i) ->
                Map.entry(
                    rs.getObject("signal_id", UUID.class),
                    new WebSignalAction(
                        rs.getObject("id", UUID.class),
                        rs.getString("action_type"),
                        rs.getObject("processed_by_user_id", UUID.class),
                        rs.getTimestamp("processed_at").toInstant(),
                        rs.getObject("result_task_id", UUID.class),
                        null,
                        null)))
            .list();
    var taskIds =
        actions.stream()
            .map(a -> a.getValue().taskId())
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    Map<UUID, TaskSnapshot> related =
        taskIds.isEmpty()
            ? Map.of()
            : tasks.listSnapshotsByIds(workspaceId, projectId, taskIds).stream()
                .collect(Collectors.toMap(TaskSnapshot::id, Function.identity()));
    for (var row : actions) {
      var action = row.getValue();
      TaskSnapshot task = action.taskId() == null ? null : related.get(action.taskId());
      bySignal.put(
          row.getKey(),
          task == null
              ? action
              : new WebSignalAction(
                  action.id(),
                  action.type(),
                  action.processedByUserId(),
                  action.processedAt(),
                  task.id(),
                  task.title(),
                  task.label()));
    }
    return bySignal;
  }
}
