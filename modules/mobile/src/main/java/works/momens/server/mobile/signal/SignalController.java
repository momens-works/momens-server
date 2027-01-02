package works.momens.server.mobile.signal;

import java.security.Principal;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import works.momens.server.common.api.CurrentUser;
import works.momens.server.common.api.CursorPageParams;
import works.momens.server.mobile.signal.dto.response.ConvertToTaskResponse;
import works.momens.server.mobile.signal.dto.response.DismissResponse;
import works.momens.server.mobile.signal.dto.response.ReviewResponse;
import works.momens.server.mobile.signal.dto.response.SignalDetailResponse;
import works.momens.server.mobile.signal.dto.response.SignalListResponse;
import works.momens.server.signal.SignalActionResult;
import works.momens.server.signal.SignalActionService;
import works.momens.server.signal.SignalDetailService;
import works.momens.server.signal.SignalListService;
import works.momens.server.signal.SignalListStatus;
import works.momens.server.signal.SignalSort;
import works.momens.server.signal.SignalType;

/** 모바일 시그널 HTTP 계약을 소유하며 도메인 정책은 signal API에 위임합니다. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mobile")
class SignalController implements SignalControllerDocs {

  /**
   * 시그널 목록의 기본 페이지 크기입니다.
   *
   * <p>화면별 기본 페이지 크기를 정하는 UX 설정이며, 페이지 크기 상한은 signal 모듈에서 정합니다.
   */
  static final int SIGNAL_LIST_PAGE_SIZE = 5;

  private final SignalListService signalListService;
  private final SignalDetailService signalDetailService;
  private final SignalActionService signalActionService;

  @Override
  @GetMapping(path = "/projects/{projectId}/signals", version = "1")
  public SignalListResponse listSignals(
      @PathVariable UUID projectId,
      @RequestParam(name = "status", defaultValue = "unprocessed") SignalListStatus status,
      @RequestParam(name = "type", required = false) Optional<SignalType> type,
      @RequestParam(name = "sort", defaultValue = "latest") SignalSort sort,
      @RequestParam(name = "cursor", required = false) String cursor,
      @RequestParam(name = "limit", required = false) Integer limit,
      Principal principal) {
    CursorPageParams params = CursorPageParams.resolve(cursor, limit, SIGNAL_LIST_PAGE_SIZE);
    return SignalListResponse.from(
        signalListService.listByStatus(
            projectId,
            CurrentUser.id(principal),
            status,
            type.orElse(null),
            sort,
            params.cursor(),
            params.pageSize()));
  }

  @Override
  @GetMapping(path = "/signals/{signalId}", version = "1")
  public SignalDetailResponse getSignal(@PathVariable UUID signalId, Principal principal) {
    return SignalDetailResponse.from(
        signalDetailService.getDetail(signalId, CurrentUser.id(principal)));
  }

  @Override
  @PostMapping(path = "/signals/{signalId}/actions/convert-to-task", version = "1")
  public ResponseEntity<ConvertToTaskResponse> convertToTask(
      @PathVariable UUID signalId, Principal principal) {
    SignalActionResult result =
        signalActionService.convertToTask(signalId, CurrentUser.id(principal));
    HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
    return ResponseEntity.status(status).body(ConvertToTaskResponse.from(result));
  }

  @Override
  @PostMapping(path = "/signals/{signalId}/actions/dismiss", version = "1")
  public DismissResponse dismiss(@PathVariable UUID signalId, Principal principal) {
    SignalActionResult result = signalActionService.dismiss(signalId, CurrentUser.id(principal));
    return DismissResponse.from(result);
  }

  @Override
  @PostMapping(path = "/signals/{signalId}/actions/review", version = "1")
  public ReviewResponse review(@PathVariable UUID signalId, Principal principal) {
    return ReviewResponse.from(signalActionService.review(signalId, CurrentUser.id(principal)));
  }
}
