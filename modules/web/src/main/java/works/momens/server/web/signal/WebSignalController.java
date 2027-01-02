package works.momens.server.web.signal;

import jakarta.validation.Valid;
import java.security.Principal;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import works.momens.server.common.api.CurrentUser;
import works.momens.server.signal.SignalActionService;
import works.momens.server.signal.SignalInbox;
import works.momens.server.signal.SignalInbox.WebSignal;
import works.momens.server.signal.SignalInbox.WebSignalPage;
import works.momens.server.web.signal.dto.request.ConvertSignalRequest;
import works.momens.server.web.signal.dto.request.LinkSignalTaskRequest;
import works.momens.server.web.signal.dto.request.RestoreSignalRequest;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class WebSignalController implements WebSignalControllerDocs {
  private final SignalInbox inbox;
  private final SignalActionService actions;

  @Override
  @GetMapping(path = "/projects/{projectId}/signals", version = "1")
  public WebSignalPage list(
      @PathVariable UUID projectId,
      @RequestParam(defaultValue = "pending") String state,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "50") int limit,
      Principal principal) {
    return inbox.list(projectId, CurrentUser.id(principal), state, q, cursor, limit);
  }

  @Override
  @GetMapping(path = "/tasks/{taskId}/signals", version = "1")
  public WebSignalPage forTask(@PathVariable UUID taskId, Principal principal) {
    return inbox.forTask(taskId, CurrentUser.id(principal));
  }

  @Override
  @GetMapping(path = "/signals/{signalId}", version = "1")
  public WebSignal detail(@PathVariable UUID signalId, Principal principal) {
    return inbox.detail(signalId, CurrentUser.id(principal));
  }

  @Override
  @PostMapping(path = "/signals/{signalId}/actions/convert-to-task", version = "1")
  public WebSignal convert(
      @PathVariable UUID signalId,
      @Valid @RequestBody ConvertSignalRequest request,
      Principal principal) {
    var user = CurrentUser.id(principal);
    actions.convertEdited(
        signalId,
        user,
        new SignalActionService.EditedTask(
            request.title(),
            request.description(),
            request.status(),
            request.milestoneId(),
            request.priority(),
            request.roles() == null ? Set.of() : Set.copyOf(request.roles()),
            request.assigneeId(),
            request.dueDate(),
            request.startDate(),
            request.stateId(),
            request.labelIds()));
    return inbox.detail(signalId, user);
  }

  @Override
  @PostMapping(path = "/signals/{signalId}/actions/link-task", version = "1")
  public WebSignal link(
      @PathVariable UUID signalId,
      @Valid @RequestBody LinkSignalTaskRequest request,
      Principal principal) {
    var user = CurrentUser.id(principal);
    actions.linkTask(signalId, user, request.taskId());
    return inbox.detail(signalId, user);
  }

  @Override
  @PostMapping(path = "/signals/{signalId}/actions/dismiss", version = "1")
  public WebSignal dismiss(@PathVariable UUID signalId, Principal principal) {
    var user = CurrentUser.id(principal);
    actions.dismiss(signalId, user);
    return inbox.detail(signalId, user);
  }

  @Override
  @PostMapping(path = "/signals/{signalId}/actions/restore", version = "1")
  public WebSignal restore(
      @PathVariable UUID signalId,
      @Valid @RequestBody RestoreSignalRequest request,
      Principal principal) {
    var user = CurrentUser.id(principal);
    actions.restore(signalId, user, request.actionId());
    return inbox.detail(signalId, user);
  }
}
