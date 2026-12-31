package works.momens.server.mcp.tools.internal;

import static works.momens.server.mcp.tools.internal.McpToolInputs.argument;
import static works.momens.server.mcp.tools.internal.McpToolInputs.date;

import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import works.momens.server.mcp.transport.McpAuthenticationContext;
import works.momens.server.project.core.CreateProjectCommand;
import works.momens.server.project.core.ProjectCreator;
import works.momens.server.project.core.ProjectDetail;
import works.momens.server.project.core.ProjectDetailReader;
import works.momens.server.project.core.ProjectHealthStatus;
import works.momens.server.project.core.ProjectStatus;
import works.momens.server.project.core.ProjectWriter;
import works.momens.server.project.core.UpdateProjectCommand;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;
import works.momens.server.workspace.membership.WorkspaceRole;

/** 웹의 프로젝트 생성·소유자 변경과 같이 admin 이상만 프로젝트를 만들고 수정할 수 있습니다. */
@Service
@RequiredArgsConstructor
class McpProjectToolService {
  private final WorkspaceMembershipReader memberships;
  private final ProjectDetailReader projects;
  private final ProjectCreator projectCreator;
  private final ProjectWriter projectWriter;

  String createProject(McpAuthenticationContext context, JsonNode args) {
    requireAdmin(context);
    return McpWriteToolText.createdProject(
        projectCreator.create(
            new CreateProjectCommand(
                context.workspaceId(),
                context.userId(),
                argument(args, "name"),
                argument(args, "description"),
                date(argument(args, "target_date"), "target_date"),
                healthStatus(args),
                null,
                argument(args, "summary"),
                null,
                null,
                null,
                List.of(),
                null)));
  }

  String updateProject(McpAuthenticationContext context, JsonNode args) {
    requireAdmin(context);
    ProjectDetail current =
        McpToolReferences.resolveProject(
            projects.listDetailsByWorkspaceId(context.workspaceId()), argument(args, "project"));
    return McpWriteToolText.updatedProject(
        projectWriter.update(
            new UpdateProjectCommand(
                current.id(),
                argument(args, "name"),
                argument(args, "description"),
                args.has("description"),
                argument(args, "summary"),
                args.has("summary"),
                date(argument(args, "target_date"), "target_date"),
                args.has("target_date"),
                status(args),
                healthStatus(args))));
  }

  private void requireAdmin(McpAuthenticationContext context) {
    if (memberships
        .roleOf(context.workspaceId(), context.userId())
        .filter(role -> role.isAtLeast(WorkspaceRole.ADMIN))
        .isEmpty()) {
      throw new McpToolInputException(
          "Only workspace admins and owners can create or update projects.");
    }
  }

  private static ProjectStatus status(JsonNode args) {
    String value = argument(args, "status");
    return value.isEmpty()
        ? null
        : ProjectStatus.from(value.toLowerCase(Locale.ROOT))
            .orElseThrow(() -> new McpToolInputException("Invalid status"));
  }

  private static ProjectHealthStatus healthStatus(JsonNode args) {
    String value = argument(args, "health_status");
    return value.isEmpty()
        ? null
        : ProjectHealthStatus.from(value.toLowerCase(Locale.ROOT))
            .orElseThrow(() -> new McpToolInputException("Invalid health_status"));
  }
}
