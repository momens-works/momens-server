package works.momens.server.web.project;

import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import works.momens.server.common.api.CurrentUser;
import works.momens.server.web.dto.response.WebMessageResponse;
import works.momens.server.web.project.dto.request.CreateMilestoneSourceRefRequest;
import works.momens.server.web.project.dto.response.CreateMilestoneSourceRefResponse;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class ProjectLinkController implements ProjectLinkControllerDocs {

  private final ProjectLinkService projectLinkService;

  @Override
  @PostMapping(path = "/projects/{projectId}/memories/{memoryId}", version = "1")
  @ResponseStatus(HttpStatus.CREATED)
  public WebMessageResponse linkProjectMemory(
      @PathVariable UUID projectId, @PathVariable UUID memoryId, Principal principal) {
    projectLinkService.linkProjectMemory(projectId, memoryId, CurrentUser.id(principal));
    return new WebMessageResponse("linked");
  }

  @Override
  @DeleteMapping(path = "/projects/{projectId}/memories/{memoryId}", version = "1")
  public WebMessageResponse unlinkProjectMemory(
      @PathVariable UUID projectId, @PathVariable UUID memoryId, Principal principal) {
    projectLinkService.unlinkProjectMemory(projectId, memoryId, CurrentUser.id(principal));
    return new WebMessageResponse("unlinked");
  }

  @Override
  @PostMapping(path = "/milestones/{milestoneId}/memories/{memoryId}", version = "1")
  @ResponseStatus(HttpStatus.CREATED)
  public WebMessageResponse linkMilestoneMemory(
      @PathVariable UUID milestoneId, @PathVariable UUID memoryId, Principal principal) {
    projectLinkService.linkMilestoneMemory(milestoneId, memoryId, CurrentUser.id(principal));
    return new WebMessageResponse("linked");
  }

  @Override
  @DeleteMapping(path = "/milestones/{milestoneId}/memories/{memoryId}", version = "1")
  public WebMessageResponse unlinkMilestoneMemory(
      @PathVariable UUID milestoneId, @PathVariable UUID memoryId, Principal principal) {
    projectLinkService.unlinkMilestoneMemory(milestoneId, memoryId, CurrentUser.id(principal));
    return new WebMessageResponse("unlinked");
  }

  @Override
  @PostMapping(path = "/milestones/{milestoneId}/projects/{projectId}", version = "1")
  @ResponseStatus(HttpStatus.CREATED)
  public WebMessageResponse linkMilestoneProject(
      @PathVariable UUID milestoneId, @PathVariable UUID projectId, Principal principal) {
    projectLinkService.linkMilestoneProject(milestoneId, projectId, CurrentUser.id(principal));
    return new WebMessageResponse("linked");
  }

  @Override
  @DeleteMapping(path = "/milestones/{milestoneId}/projects/{projectId}", version = "1")
  public WebMessageResponse unlinkMilestoneProject(
      @PathVariable UUID milestoneId, @PathVariable UUID projectId, Principal principal) {
    projectLinkService.unlinkMilestoneProject(milestoneId, projectId, CurrentUser.id(principal));
    return new WebMessageResponse("unlinked");
  }

  @Override
  @PostMapping(path = "/milestones/{milestoneId}/source-refs", version = "1")
  @ResponseStatus(HttpStatus.CREATED)
  public CreateMilestoneSourceRefResponse createMilestoneSourceRef(
      @PathVariable UUID milestoneId,
      @Valid @RequestBody CreateMilestoneSourceRefRequest request,
      Principal principal) {
    UUID sourceRefId =
        projectLinkService.createMilestoneSourceRef(
            milestoneId,
            CurrentUser.id(principal),
            request.sourceUrl(),
            request.sourceType(),
            request.title());
    return new CreateMilestoneSourceRefResponse(sourceRefId, "linked");
  }

  @Override
  @DeleteMapping(path = "/milestones/{milestoneId}/source-refs/{sourceRefId}", version = "1")
  public WebMessageResponse unlinkMilestoneSourceRef(
      @PathVariable UUID milestoneId, @PathVariable UUID sourceRefId, Principal principal) {
    projectLinkService.unlinkMilestoneSourceRef(
        milestoneId, sourceRefId, CurrentUser.id(principal));
    return new WebMessageResponse("unlinked");
  }
}
