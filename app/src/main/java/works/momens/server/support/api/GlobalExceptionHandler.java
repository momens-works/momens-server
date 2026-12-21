package works.momens.server.support.api;

import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.exc.MismatchedInputException;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.ErrorCode;
import works.momens.server.common.api.ErrorResponse;
import works.momens.server.common.api.FieldValidationDetails;
import works.momens.server.common.api.FieldValidationException;

/**
 * Spring MVC 예외의 status·헤더는 보존하고 본문만 공통 에러 형식으로 변환합니다. 내부 예외 메시지·SQL·secret은 응답에 노출하지 않습니다.
 *
 * <p>필터 단계의 인증·인가 거부는 여기서 잡히지 않으므로 auth의 entry point와 denied handler가 처리합니다.
 */
@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private final ObjectMapper objectMapper;

  @ExceptionHandler(BusinessException.class)
  public ResponseEntity<ErrorResponse> handleBusiness(BusinessException e) {
    ErrorCode errorCode = e.getErrorCode();
    log.warn("business error code={} status={}", errorCode.code(), errorCode.status());
    return jsonResponse(HttpStatusCode.valueOf(errorCode.status()))
        .body(ErrorResponse.of(errorCode.code(), e.getMessage(), e.getDetails()));
  }

  @ExceptionHandler(OptimisticLockingFailureException.class)
  public ResponseEntity<ErrorResponse> handleConcurrentModification(
      OptimisticLockingFailureException exception) {
    return handleBusiness(new BusinessException(CommonErrorCode.COMMON_CONCURRENT_MODIFICATION));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ErrorResponse> handleUnexpected(Exception e) {
    ErrorCode errorCode = CommonErrorCode.COMMON_INTERNAL_SERVER_ERROR;
    log.error("unexpected error", e);
    return jsonResponse(HttpStatusCode.valueOf(errorCode.status()))
        .body(ErrorResponse.of(errorCode.code(), errorCode.defaultMessage(), null));
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldValidationDetails.FieldViolation> fields =
        ex.getBindingResult().getFieldErrors().stream().map(this::toFieldErrorDetail).toList();
    return validationFailed(fields, headers, status);
  }

  /**
   * 요청 body의 enum 또는 날짜 필드를 해당 타입으로 변환할 수 없으면 {@code COMMON_VALIDATION_FAILED}와 오류가 발생한 필드 이름을
   * 반환합니다. 허용되지 않는 문자열뿐 아니라 숫자, 배열, 객체처럼 문자열이 아닌 값도 동일하게 처리합니다.
   *
   * <p>JSON 문법 오류처럼 그 밖의 원인으로 요청 body를 읽지 못하면 기존과 동일하게 {@code COMMON_BAD_REQUEST}를 반환합니다.
   */
  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    if (ex.getCause() instanceof MismatchedInputException cause
        && cause.getTargetType() != null
        && (cause.getTargetType().isEnum() || cause.getTargetType() == LocalDate.class)) {
      FieldValidationDetails.FieldViolation field =
          new FieldValidationDetails.FieldViolation(
              jsonFieldName(cause), FieldValidationException.DEFAULT_REASON);
      return validationFailed(List.of(field), headers, status);
    }
    return super.handleHttpMessageNotReadable(ex, headers, status, request);
  }

  /**
   * 쿼리 파라미터의 타입 변환에 실패하면 타입에 관계없이 {@code COMMON_VALIDATION_FAILED}와 해당 파라미터 이름을 반환합니다. {@code
   * Optional}, 배열, 컬렉션으로 선언된 쿼리 파라미터도 원소의 타입 변환에 실패하면 동일한 형식으로 응답합니다. 경로 변수의 타입 변환에 실패한 경우에는 {@code
   * COMMON_BAD_REQUEST}를 반환합니다.
   */
  @Override
  protected ResponseEntity<Object> handleTypeMismatch(
      TypeMismatchException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    if (ex instanceof MethodArgumentTypeMismatchException cause
        && cause.getParameter().hasParameterAnnotation(RequestParam.class)) {
      FieldValidationDetails.FieldViolation field =
          new FieldValidationDetails.FieldViolation(
              cause.getName(), FieldValidationException.DEFAULT_REASON);
      return validationFailed(List.of(field), headers, status);
    }
    return super.handleTypeMismatch(ex, headers, status, request);
  }

  /** 필수 쿼리 파라미터가 누락되면 {@code COMMON_VALIDATION_FAILED}와 해당 쿼리 파라미터 이름을 응답합니다. */
  @Override
  protected ResponseEntity<Object> handleMissingServletRequestParameter(
      MissingServletRequestParameterException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    FieldValidationDetails.FieldViolation field =
        new FieldValidationDetails.FieldViolation(
            ex.getParameterName(), FieldValidationException.DEFAULT_REASON);
    return validationFailed(List.of(field), headers, status);
  }

  /**
   * 지원하지 않는 HTTP 메서드에 대한 요청은 DEBUG 레벨로 기록합니다. MCP 클라이언트의 정상적인 연결 과정에서도 발생할 수 있는 요청이므로 운영상 경고로 분류하지
   * 않습니다.
   */
  @Override
  protected ResponseEntity<Object> handleHttpRequestMethodNotSupported(
      HttpRequestMethodNotSupportedException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return handleExceptionInternal(ex, null, headers, status, request);
  }

  private static ResponseEntity<Object> validationFailed(
      List<FieldValidationDetails.FieldViolation> fields,
      HttpHeaders headers,
      HttpStatusCode status) {
    log.debug("validation failed fields={}", fields.size());
    ErrorCode errorCode = CommonErrorCode.COMMON_VALIDATION_FAILED;
    Object body =
        ErrorResponse.of(
            errorCode.code(), errorCode.defaultMessage(), new FieldValidationDetails(fields));
    return jsonResponse(status).headers(headers).body(body);
  }

  private static String jsonFieldName(JacksonException ex) {
    List<JacksonException.Reference> path = ex.getPath();
    return path.isEmpty() ? null : path.getLast().getPropertyName();
  }

  /**
   * 그 외 Spring MVC 표준 예외 공통 처리.
   *
   * <p>프레임워크가 정한 status와 헤더(405의 {@code Allow}, 415의 {@code Accept} 등)는 보존하고 body만 Standard shape로
   * 교체합니다. 매핑되지 않은 드문 status는 status 계열에 맞춰 4xx는 {@code COMMON_BAD_REQUEST}, 5xx는 {@code
   * COMMON_INTERNAL_SERVER_ERROR}로 떨어집니다(해당 예외를 던지는 엔드포인트가 생기면 전용 코드를 추가).
   */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex,
      Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    if (statusCode.is5xxServerError()) {
      log.error(
          "server error status={} type={}", statusCode.value(), ex.getClass().getSimpleName(), ex);
    } else {
      log.debug(
          "request error status={} type={}", statusCode.value(), ex.getClass().getSimpleName());
    }
    ErrorCode errorCode = toErrorCode(statusCode);
    Object responseBody = ErrorResponse.of(errorCode.code(), errorCode.defaultMessage(), null);
    return jsonResponse(statusCode).headers(headers).body(responseBody);
  }

  /**
   * {@code Content-Type}을 미리 지정하여 요청의 {@code Accept} 헤더에 따른 응답 형식 선택을 생략합니다. 지정하지 않으면 JSON을 허용하지 않는
   * 요청에서 본문 작성에 실패하여 상태 코드가 401이나 500으로 변경될 수 있습니다.
   */
  private static ResponseEntity.BodyBuilder jsonResponse(HttpStatusCode status) {
    return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON);
  }

  private static ErrorCode toErrorCode(HttpStatusCode statusCode) {
    return switch (statusCode.value()) {
      case 400 -> CommonErrorCode.COMMON_BAD_REQUEST;
      case 404 -> CommonErrorCode.COMMON_NOT_FOUND;
      case 405 -> CommonErrorCode.COMMON_METHOD_NOT_ALLOWED;
      case 415 -> CommonErrorCode.COMMON_UNSUPPORTED_MEDIA_TYPE;
      // 미매핑 status는 status 계열에 맞춰 폴백(4xx에 서버 오류 코드가 붙는 모순 방지).
      // 해당 예외를 던지는 엔드포인트가 실제로 생기면 전용 코드를 추가한다.
      default ->
          statusCode.is5xxServerError()
              ? CommonErrorCode.COMMON_INTERNAL_SERVER_ERROR
              : CommonErrorCode.COMMON_BAD_REQUEST;
    };
  }

  private FieldValidationDetails.FieldViolation toFieldErrorDetail(FieldError fieldError) {
    String reason = fieldError.getDefaultMessage();
    return new FieldValidationDetails.FieldViolation(
        toJsonFieldName(fieldError.getField()),
        reason == null ? FieldValidationException.DEFAULT_REASON : reason);
  }

  private String toJsonFieldName(String field) {
    return objectMapper
        .serializationConfig()
        .getPropertyNamingStrategy()
        .nameForField(null, null, field);
  }
}
