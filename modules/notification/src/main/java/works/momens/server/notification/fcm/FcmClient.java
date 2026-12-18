package works.momens.server.notification.fcm;

import java.util.List;

/**
 * FCM 전송 adapter 경계. 발송기가 Firebase SDK 세부를 모른 채 token 목록과 메시지로 전송하고 token별 결과를 받는다.
 *
 * <p>구현은 예외를 던지지 않고 전송 실패를 결과로 분류해 돌려준다. 한 기기의 실패가 다른 기기의 발송을 막지 않아야 하기 때문이다.
 */
public interface FcmClient {

  /** 오류 코드가 없을 때의 값. 호출 자체가 네트워크 오류로 실패해 FCM 오류 코드를 받지 못한 경우가 여기에 해당한다. */
  String NO_ERROR_CODE = "none";

  /**
   * 일시 실패로 분류될 수 있는 FCM 오류 코드. 재시도 소진 지표가 부팅 시점에 태그 값을 미리 등록하는 데 쓴다. 무효 token 오류는 재시도하지 않으므로 포함하지
   * 않는다.
   */
  List<String> TRANSIENT_ERROR_CODES =
      List.of(
          "invalid_argument",
          "third_party_auth_error",
          "internal",
          "quota_exceeded",
          "unavailable");

  /** tokens와 같은 순서로 token별 결과를 돌려준다. */
  List<FcmSendResponse> send(List<String> tokens, PushMessage message);

  enum FcmSendResult {
    SENT,
    /** 무효·만료 token. 재시도하지 않고 설치를 비활성화한다. */
    INVALID_TOKEN,
    /** 일시 실패. 백오프 후 재시도한다. */
    TRANSIENT_FAILURE
  }

  /**
   * token 하나의 전송 결과와 FCM 오류 코드.
   *
   * @param errorCode 소문자 snake_case FCM 오류 코드. 성공했거나 코드를 받지 못했으면 {@link #NO_ERROR_CODE}
   */
  record FcmSendResponse(FcmSendResult result, String errorCode) {

    public static FcmSendResponse sent() {
      return new FcmSendResponse(FcmSendResult.SENT, NO_ERROR_CODE);
    }
  }
}
