package works.momens.server.web.minsu;

import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import works.momens.server.common.api.CurrentUser;
import works.momens.server.web.minsu.dto.request.MinsuQueryRequest;
import works.momens.server.web.minsu.dto.response.MinsuQueryResponse;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/minsu")
@RequiredArgsConstructor
class MinsuQueryController implements MinsuQueryControllerDocs {
  private final MinsuQueryService service;

  @Override
  @PostMapping(path = "/query", version = "1")
  public MinsuQueryResponse queryMinsu(
      @PathVariable UUID workspaceId,
      @Valid @RequestBody MinsuQueryRequest request,
      Principal principal) {
    return MinsuQueryResponse.from(service.search(workspaceId, CurrentUser.id(principal), request));
  }
}
