package works.momens.server.notification.fcm;

import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.MulticastMessage;
import com.google.firebase.messaging.Notification;
import com.google.firebase.messaging.SendResponse;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Firebase Admin SDK 기반 FCM adapter.
 *
 * <p>multicast 요청은 Admin SDK 한도에 맞춰 최대 500개 token 단위로 분할한다. token·Firebase 인증 정보·notification 본문
 * 원문은 오류 로그에 남기지 않는다.
 *
 * <p>multicast 호출 1회를 Observation으로 남긴다. token별 최종 결과는 발송 원장의 종료 지표가 센다. 실패한 호출의 예외는 Observation에
 * 넘기지 않는다. trace export가 켜진 환경에서는 예외 메시지가 span에 기록되므로 로그와 같은 기준을 적용한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "momens.notification.push.enabled", havingValue = "true")
class FirebaseFcmClient implements FcmClient {

  /** FCM multicast 1회 한도(Admin SDK sendEachForMulticast). */
  private static final int MULTICAST_LIMIT = 500;

  private static final String OBSERVATION_NAME = "momens.notification.push.fcm.send";

  private final FirebaseMessaging firebaseMessaging;
  private final ObservationRegistry observationRegistry;

  @Override
  public List<FcmSendResponse> send(List<String> tokens, PushMessage message) {
    List<FcmSendResponse> results = new ArrayList<>(tokens.size());
    for (int from = 0; from < tokens.size(); from += MULTICAST_LIMIT) {
      List<String> chunk = tokens.subList(from, Math.min(from + MULTICAST_LIMIT, tokens.size()));
      results.addAll(sendChunk(chunk, message));
    }
    return results;
  }

  private List<FcmSendResponse> sendChunk(List<String> tokens, PushMessage message) {
    MulticastMessage multicast =
        MulticastMessage.builder()
            .addAllTokens(tokens)
            .setNotification(
                Notification.builder().setTitle(message.title()).setBody(message.body()).build())
            .putAllData(message.data())
            .build();
    // 성공했을 때만 completed로 덮어쓴다. 예상하지 못한 예외로 끝나도 시계열마다 태그 집합이 같다.
    // timer는 Observation handler가 첫 호출에서 만든다. 호출이 있을 때만 의미가 있는 시계열이라 0으로 미리
    // 등록하지 않는다. 첫 호출 전에 시계열이 없는 것이 정상이다.
    Observation observation =
        Observation.start(OBSERVATION_NAME, observationRegistry)
            .lowCardinalityKeyValue("outcome", "call_failed");
    try {
      List<SendResponse> responses =
          firebaseMessaging.sendEachForMulticast(multicast).getResponses();
      observation.lowCardinalityKeyValue("outcome", "completed");
      return responses.stream().map(FirebaseFcmClient::classify).toList();
    } catch (FirebaseMessagingException e) {
      // 호출 자체가 실패하면(네트워크·인증 등) 전 기기 일시 실패로 두고 백오프 재시도에 맡긴다.
      log.warn(
          "FCM multicast 호출 실패 devices={} errorCode={}", tokens.size(), e.getMessagingErrorCode());
      return Collections.nCopies(
          tokens.size(),
          new FcmSendResponse(
              FcmSendResult.TRANSIENT_FAILURE, errorCodeValue(e.getMessagingErrorCode())));
    } finally {
      observation.stop();
    }
  }

  private static FcmSendResponse classify(SendResponse response) {
    if (response.isSuccessful()) {
      return FcmSendResponse.sent();
    }
    MessagingErrorCode errorCode =
        response.getException() == null ? null : response.getException().getMessagingErrorCode();
    // UNREGISTERED는 만료·삭제된 token, SENDER_ID_MISMATCH는 다른 Firebase 프로젝트의 token이다. 둘 다
    // token 자체가 무효라 재시도해도 회복되지 않으므로 설치를 비활성화한다. INVALID_ARGUMENT는 token뿐
    // 아니라 메시지 payload 오류로도 발생하므로 여기서 무효 token으로 단정하지 않는다. 서버 payload 버그로
    // 멀쩡한 기기를 무더기로 비활성화하는 오작동을 막기 위해 일시 실패로 두고 재시도 경로에 맡긴다.
    if (errorCode == MessagingErrorCode.UNREGISTERED
        || errorCode == MessagingErrorCode.SENDER_ID_MISMATCH) {
      return new FcmSendResponse(FcmSendResult.INVALID_TOKEN, errorCodeValue(errorCode));
    }
    return new FcmSendResponse(FcmSendResult.TRANSIENT_FAILURE, errorCodeValue(errorCode));
  }

  private static String errorCodeValue(MessagingErrorCode errorCode) {
    return errorCode == null ? NO_ERROR_CODE : errorCode.name().toLowerCase(Locale.ROOT);
  }
}
