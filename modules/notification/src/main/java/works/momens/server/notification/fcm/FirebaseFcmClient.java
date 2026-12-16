package works.momens.server.notification.fcm;

import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.MulticastMessage;
import com.google.firebase.messaging.Notification;
import com.google.firebase.messaging.SendResponse;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Firebase Admin SDK 기반 FCM adapter.
 *
 * <p>multicast 요청은 Admin SDK 한도에 맞춰 최대 500개 token 단위로 분할한다. token·Firebase 인증 정보·notification 본문
 * 원문은 오류 로그에 남기지 않는다.
 *
 * <p>multicast 호출 1회를 Observation으로 남기고, token별 결과를 counter로 센다. 일시 실패가 재시도로 회복되면 원장 종료 지표에는 남지
 * 않으므로 즉시 결과는 여기서만 보인다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "momens.notification.push.enabled", havingValue = "true")
class FirebaseFcmClient implements FcmClient {

  /** FCM multicast 1회 한도(Admin SDK sendEachForMulticast). */
  private static final int MULTICAST_LIMIT = 500;

  private static final String OBSERVATION_NAME = "momens.notification.push.fcm.send";
  private static final String RESULTS = "momens.notification.push.fcm.results";

  private final FirebaseMessaging firebaseMessaging;
  private final ObservationRegistry observationRegistry;
  private final MeterRegistry meterRegistry;

  FirebaseFcmClient(
      FirebaseMessaging firebaseMessaging,
      ObservationRegistry observationRegistry,
      MeterRegistry meterRegistry) {
    this.firebaseMessaging = firebaseMessaging;
    this.observationRegistry = observationRegistry;
    this.meterRegistry = meterRegistry;
    for (FcmSendResult result : FcmSendResult.values()) {
      meterRegistry.counter(RESULTS, "outcome", tagValue(result));
    }
  }

  @Override
  public List<FcmSendResult> send(List<String> tokens, PushMessage message) {
    List<FcmSendResult> results = new ArrayList<>(tokens.size());
    for (int from = 0; from < tokens.size(); from += MULTICAST_LIMIT) {
      List<String> chunk = tokens.subList(from, Math.min(from + MULTICAST_LIMIT, tokens.size()));
      results.addAll(sendChunk(chunk, message));
    }
    results.forEach(
        result -> meterRegistry.counter(RESULTS, "outcome", tagValue(result)).increment());
    return results;
  }

  private List<FcmSendResult> sendChunk(List<String> tokens, PushMessage message) {
    MulticastMessage multicast =
        MulticastMessage.builder()
            .addAllTokens(tokens)
            .setNotification(
                Notification.builder().setTitle(message.title()).setBody(message.body()).build())
            .putAllData(message.data())
            .build();
    Observation observation = Observation.start(OBSERVATION_NAME, observationRegistry);
    try {
      List<SendResponse> responses =
          firebaseMessaging.sendEachForMulticast(multicast).getResponses();
      observation.lowCardinalityKeyValue("outcome", "completed");
      return responses.stream().map(FirebaseFcmClient::classify).toList();
    } catch (FirebaseMessagingException e) {
      // 호출 자체가 실패하면(네트워크·인증 등) 전 기기 일시 실패로 두고 백오프 재시도에 맡긴다.
      log.warn(
          "FCM multicast 호출 실패 devices={} errorCode={}", tokens.size(), e.getMessagingErrorCode());
      observation.lowCardinalityKeyValue("outcome", "call_failed");
      observation.error(e);
      return Collections.nCopies(tokens.size(), FcmSendResult.TRANSIENT_FAILURE);
    } catch (RuntimeException e) {
      // 예상하지 못한 예외는 그대로 던지되, 시계열마다 태그 집합이 같도록 outcome을 채운다.
      observation.lowCardinalityKeyValue("outcome", "call_failed");
      observation.error(e);
      throw e;
    } finally {
      observation.stop();
    }
  }

  private static String tagValue(FcmSendResult result) {
    return result.name().toLowerCase(Locale.ROOT);
  }

  private static FcmSendResult classify(SendResponse response) {
    if (response.isSuccessful()) {
      return FcmSendResult.SENT;
    }
    MessagingErrorCode errorCode =
        response.getException() == null ? null : response.getException().getMessagingErrorCode();
    // UNREGISTERED는 만료·삭제된 token, SENDER_ID_MISMATCH는 다른 Firebase 프로젝트의 token이다. 둘 다
    // token 자체가 무효라 재시도해도 회복되지 않으므로 설치를 비활성화한다. INVALID_ARGUMENT는 token뿐
    // 아니라 메시지 payload 오류로도 발생하므로 여기서 무효 token으로 단정하지 않는다. 서버 payload 버그로
    // 멀쩡한 기기를 무더기로 비활성화하는 오작동을 막기 위해 일시 실패로 두고 재시도 경로에 맡긴다.
    if (errorCode == MessagingErrorCode.UNREGISTERED
        || errorCode == MessagingErrorCode.SENDER_ID_MISMATCH) {
      return FcmSendResult.INVALID_TOKEN;
    }
    return FcmSendResult.TRANSIENT_FAILURE;
  }
}
