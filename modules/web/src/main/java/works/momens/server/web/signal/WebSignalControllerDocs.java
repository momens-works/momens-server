package works.momens.server.web.signal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.security.Principal;
import java.util.UUID;
import works.momens.server.common.api.ApiException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.project.core.ProjectErrorCode;
import works.momens.server.project.task.TaskErrorCode;
import works.momens.server.signal.SignalErrorCode;
import works.momens.server.signal.SignalInbox.WebSignal;
import works.momens.server.signal.SignalInbox.WebSignalPage;
import works.momens.server.web.signal.dto.request.ConvertSignalRequest;
import works.momens.server.web.signal.dto.request.LinkSignalTaskRequest;
import works.momens.server.web.signal.dto.request.RestoreSignalRequest;

@Tag(name = "Web", description = "웹 진입 API")
interface WebSignalControllerDocs {
  @Operation(
      operationId = "listProjectSignals",
      summary = "프로젝트 시그널 검색",
      description = "프로젝트에서 제목에 q를 포함하는 시그널의 탭별 개수와 선택한 탭의 목록을 생성 시각 내림차순으로 반환합니다.")
  @ApiException(
      value = ProjectErrorCode.class,
      codes = {"PROJECT_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebSignalPage list(
      @Parameter(description = "프로젝트 식별자") UUID projectId,
      @Parameter(description = "pending 또는 processed") String state,
      @Parameter(description = "제목 검색어") String q,
      @Parameter(description = "직전 응답의 next_cursor") String cursor,
      @Parameter(description = "한 페이지의 항목 수. 최대 50개") int limit,
      Principal principal);

  @Operation(
      operationId = "listTaskSignals",
      summary = "작업에 연결된 시그널 조회",
      description = "작업의 생성 근거와 나중에 추가된 시그널을 처리 시각 내림차순으로 조회합니다.")
  @ApiException(
      value = TaskErrorCode.class,
      codes = {"TASK_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebSignalPage forTask(@Parameter(description = "작업 식별자") UUID taskId, Principal principal);

  @Operation(
      operationId = "getSignal",
      summary = "시그널 상세 조회",
      description = "처리한 시그널도 근거 및 처리 결과와 함께 반환합니다.")
  @ApiException(
      value = SignalErrorCode.class,
      codes = {"SIGNAL_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebSignal detail(@Parameter(description = "시그널 식별자") UUID signalId, Principal principal);

  @Operation(
      operationId = "convertSignalToTask",
      summary = "시그널을 편집한 작업으로 전환",
      description = "확정한 작업을 생성하고 시그널을 처리합니다. 같은 요청은 기존 전환 결과를 반환합니다.")
  @ApiException(SignalErrorCode.class)
  @ApiException(CommonErrorCode.class)
  WebSignal convert(
      @Parameter(description = "시그널 식별자") UUID signalId,
      ConvertSignalRequest request,
      Principal principal);

  @Operation(
      operationId = "linkSignalTask",
      summary = "시그널을 기존 작업에 연결",
      description = "같은 프로젝트의 작업에 시그널을 연결하고 처리합니다. 다른 작업에 다시 연결할 수 없습니다.")
  @ApiException(SignalErrorCode.class)
  @ApiException(
      value = TaskErrorCode.class,
      codes = {"TASK_NOT_FOUND"})
  @ApiException(CommonErrorCode.class)
  WebSignal link(
      @Parameter(description = "시그널 식별자") UUID signalId,
      LinkSignalTaskRequest request,
      Principal principal);

  @Operation(
      operationId = "dismissSignal",
      summary = "시그널 무시",
      description = "시그널을 처리함으로 이동합니다. 복원할 때 action.id를 사용합니다.")
  @ApiException(SignalErrorCode.class)
  @ApiException(CommonErrorCode.class)
  WebSignal dismiss(@Parameter(description = "시그널 식별자") UUID signalId, Principal principal);

  @Operation(
      operationId = "restoreSignal",
      summary = "무시한 시그널 복원",
      description = "지정한 무시 기록만 복원합니다. 이전 기록을 재전송해도 이후 무시 기록은 바뀌지 않습니다.")
  @ApiException(SignalErrorCode.class)
  @ApiException(CommonErrorCode.class)
  WebSignal restore(
      @Parameter(description = "시그널 식별자") UUID signalId,
      RestoreSignalRequest request,
      Principal principal);
}
