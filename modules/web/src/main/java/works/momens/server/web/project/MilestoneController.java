package works.momens.server.web.project;

import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import works.momens.server.common.api.CurrentUser;
import works.momens.server.web.project.dto.request.CreateMilestoneRequest;
import works.momens.server.web.project.dto.request.UpdateMilestoneOwnersRequest;
import works.momens.server.web.project.dto.request.UpdateWebMilestoneRequest;
import works.momens.server.web.project.dto.response.WebMilestoneResponse;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class MilestoneController implements MilestoneControllerDocs {

  private final MilestoneService milestoneService;

  @PostMapping(path = "/projects/{projectId}/milestones", version = "1")
  @ResponseStatus(HttpStatus.CREATED)
  public WebMilestoneResponse createMilestone(
      @PathVariable UUID projectId,
      @RequestBody CreateMilestoneRequest request,
      Principal principal) {
    return WebMilestoneResponse.from(
        milestoneService.create(projectId, CurrentUser.id(principal), request));
  }

  @PatchMapping(path = "/milestones/{milestoneId}", version = "1")
  public WebMilestoneResponse updateWebMilestone(
      @PathVariable UUID milestoneId,
      @Valid @RequestBody UpdateWebMilestoneRequest request,
      Principal principal) {
    return WebMilestoneResponse.from(
        milestoneService.update(milestoneId, CurrentUser.id(principal), request));
  }

  @DeleteMapping(path = "/milestones/{milestoneId}", version = "1")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteWebMilestone(
      @PathVariable UUID milestoneId,
      @RequestParam(required = false) Long version,
      Principal principal) {
    milestoneService.delete(milestoneId, CurrentUser.id(principal), version);
  }

  @PatchMapping(path = "/milestones/{milestoneId}/owners", version = "1")
  public WebMilestoneResponse updateMilestoneOwners(
      @PathVariable UUID milestoneId,
      @Valid @RequestBody UpdateMilestoneOwnersRequest request,
      Principal principal) {
    return WebMilestoneResponse.from(
        milestoneService.changeOwners(milestoneId, CurrentUser.id(principal), request));
  }
}
