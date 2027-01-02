package works.momens.server.web.project;

import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import works.momens.server.common.api.CurrentUser;
import works.momens.server.web.project.dto.request.CreateProjectStateRequest;
import works.momens.server.web.project.dto.request.EditProjectStateRequest;
import works.momens.server.web.project.dto.request.SaveProjectLabelRequest;
import works.momens.server.web.project.dto.response.WebWorkflowResponse;

@RestController
@RequestMapping("/api/projects/{projectId}")
@RequiredArgsConstructor
class WorkflowController implements WorkflowControllerDocs {
  private final WorkflowService service;

  @GetMapping(path = "/workflow", version = "1")
  public WebWorkflowResponse getProjectWorkflow(@PathVariable UUID projectId, Principal principal) {
    return service.getProjectWorkflow(projectId, CurrentUser.id(principal));
  }

  @PostMapping(path = "/states", version = "1")
  public WebWorkflowResponse createProjectState(
      @PathVariable UUID projectId,
      @Valid @RequestBody CreateProjectStateRequest request,
      Principal principal) {
    return service.createProjectState(projectId, request, CurrentUser.id(principal));
  }

  @PatchMapping(path = "/states/{id}", version = "1")
  public WebWorkflowResponse editProjectState(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody EditProjectStateRequest request,
      Principal principal) {
    return service.editProjectState(projectId, id, request, CurrentUser.id(principal));
  }

  @DeleteMapping(path = "/states/{id}", version = "1")
  public WebWorkflowResponse deleteProjectState(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @RequestParam(name = "replacement_id", required = false) UUID replacementId,
      Principal principal) {
    return service.deleteProjectState(projectId, id, replacementId, CurrentUser.id(principal));
  }

  @PostMapping(path = "/labels", version = "1")
  public WebWorkflowResponse createProjectLabel(
      @PathVariable UUID projectId,
      @Valid @RequestBody SaveProjectLabelRequest request,
      Principal principal) {
    return service.createProjectLabel(projectId, request, CurrentUser.id(principal));
  }

  @PatchMapping(path = "/labels/{id}", version = "1")
  public WebWorkflowResponse editProjectLabel(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody SaveProjectLabelRequest request,
      Principal principal) {
    return service.editProjectLabel(projectId, id, request, CurrentUser.id(principal));
  }

  @DeleteMapping(path = "/labels/{id}", version = "1")
  public WebWorkflowResponse deleteProjectLabel(
      @PathVariable UUID projectId, @PathVariable UUID id, Principal principal) {
    return service.deleteProjectLabel(projectId, id, CurrentUser.id(principal));
  }
}
