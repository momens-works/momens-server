package works.momens.server.notification.fcm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FcmTestResponses;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.MulticastMessage;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.tck.TestObservationRegistry;
import io.micrometer.observation.tck.TestObservationRegistryAssert;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import works.momens.server.notification.fcm.FcmClient.FcmSendResult;

@ExtendWith(MockitoExtension.class)
class FirebaseFcmClientTest {

  private static final PushMessage MESSAGE = new PushMessage("제목", "본문", Map.of("k", "v"));

  @Mock private FirebaseMessaging firebaseMessaging;

  private final TestObservationRegistry observationRegistry = TestObservationRegistry.create();
  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

  @Test
  @DisplayName("성공·무효 token·일시 실패를 token 순서대로 분류한다")
  void classifiesResponsesInOrder() throws Exception {
    FirebaseFcmClient client = newClient();
    BatchResponse batch = mock(BatchResponse.class);
    when(batch.getResponses())
        .thenReturn(
            List.of(
                FcmTestResponses.success(),
                FcmTestResponses.failure(MessagingErrorCode.UNREGISTERED),
                FcmTestResponses.failure(MessagingErrorCode.UNAVAILABLE)));
    when(firebaseMessaging.sendEachForMulticast(any(MulticastMessage.class))).thenReturn(batch);

    List<FcmSendResult> results = client.send(List.of("t1", "t2", "t3"), MESSAGE);

    assertThat(results)
        .containsExactly(
            FcmSendResult.SENT, FcmSendResult.INVALID_TOKEN, FcmSendResult.TRANSIENT_FAILURE);
  }

  @Test
  @DisplayName("INVALID_ARGUMENT는 무효 token으로 단정하지 않고 일시 실패로 둔다")
  void invalidArgumentIsTransientNotInvalidToken() throws Exception {
    // INVALID_ARGUMENT는 메시지 payload 오류로도 발생하므로, 서버 payload 버그로 멀쩡한 기기가
    // 비활성화되지 않도록 무효 token(설치 비활성화)이 아니라 일시 실패로 분류해야 한다.
    FirebaseFcmClient client = newClient();
    BatchResponse batch = mock(BatchResponse.class);
    when(batch.getResponses())
        .thenReturn(List.of(FcmTestResponses.failure(MessagingErrorCode.INVALID_ARGUMENT)));
    when(firebaseMessaging.sendEachForMulticast(any(MulticastMessage.class))).thenReturn(batch);

    List<FcmSendResult> results = client.send(List.of("t1"), MESSAGE);

    assertThat(results).containsExactly(FcmSendResult.TRANSIENT_FAILURE);
  }

  @Test
  @DisplayName("500개를 넘는 token은 multicast 한도 단위로 분할 전송한다")
  void chunksTokensAtMulticastLimit() throws Exception {
    FirebaseFcmClient client = newClient();
    BatchResponse firstChunk = batchOfSuccess(500);
    BatchResponse secondChunk = batchOfSuccess(100);
    when(firebaseMessaging.sendEachForMulticast(any(MulticastMessage.class)))
        .thenReturn(firstChunk)
        .thenReturn(secondChunk);

    List<String> tokens = IntStream.range(0, 600).mapToObj(i -> "token-" + i).toList();
    List<FcmSendResult> results = client.send(tokens, MESSAGE);

    assertThat(results).hasSize(600).allMatch(FcmSendResult.SENT::equals);
    verify(firebaseMessaging, times(2)).sendEachForMulticast(any(MulticastMessage.class));
  }

  @Test
  @DisplayName("multicast 호출 자체가 실패하면 전 기기 일시 실패로 분류한다")
  void wholeCallFailureIsTransientForAllTokens() throws Exception {
    FirebaseFcmClient client = newClient();
    when(firebaseMessaging.sendEachForMulticast(any(MulticastMessage.class)))
        .thenThrow(FcmTestResponses.messagingException(MessagingErrorCode.INTERNAL));

    List<FcmSendResult> results = client.send(List.of("t1", "t2"), MESSAGE);

    assertThat(results)
        .containsExactly(FcmSendResult.TRANSIENT_FAILURE, FcmSendResult.TRANSIENT_FAILURE);
  }

  @Test
  @DisplayName("token별 결과를 counter로 세고 multicast 호출을 completed로 관측한다")
  void countsResultsAndObservesCompletedCall() throws Exception {
    FirebaseFcmClient client = newClient();
    BatchResponse batch = mock(BatchResponse.class);
    when(batch.getResponses())
        .thenReturn(
            List.of(
                FcmTestResponses.success(),
                FcmTestResponses.success(),
                FcmTestResponses.failure(MessagingErrorCode.UNAVAILABLE)));
    when(firebaseMessaging.sendEachForMulticast(any(MulticastMessage.class))).thenReturn(batch);

    client.send(List.of("t1", "t2", "t3"), MESSAGE);

    assertThat(result("sent")).isEqualTo(2);
    assertThat(result("transient_failure")).isEqualTo(1);
    assertThat(result("invalid_token")).isZero();
    TestObservationRegistryAssert.assertThat(observationRegistry)
        .hasSingleObservationThat()
        .hasNameEqualTo("momens.notification.push.fcm.send")
        .hasLowCardinalityKeyValue("outcome", "completed")
        .hasBeenStopped();
  }

  @Test
  @DisplayName("multicast 호출 자체가 실패하면 call_failed와 오류로 관측한다")
  void observesFailedCall() throws Exception {
    FirebaseFcmClient client = newClient();
    when(firebaseMessaging.sendEachForMulticast(any(MulticastMessage.class)))
        .thenThrow(FcmTestResponses.messagingException(MessagingErrorCode.INTERNAL));

    client.send(List.of("t1", "t2"), MESSAGE);

    assertThat(result("transient_failure")).isEqualTo(2);
    TestObservationRegistryAssert.assertThat(observationRegistry)
        .hasSingleObservationThat()
        .hasLowCardinalityKeyValue("outcome", "call_failed")
        .assertThatError()
        .isNotNull();
  }

  @Test
  @DisplayName("예상하지 못한 예외는 그대로 던지고 관측을 call_failed로 닫는다")
  void observesUnexpectedExceptionAndRethrows() throws Exception {
    FirebaseFcmClient client = newClient();
    when(firebaseMessaging.sendEachForMulticast(any(MulticastMessage.class)))
        .thenThrow(new IllegalStateException("boom"));

    assertThatThrownBy(() -> client.send(List.of("t1"), MESSAGE))
        .isInstanceOf(IllegalStateException.class);

    TestObservationRegistryAssert.assertThat(observationRegistry)
        .hasSingleObservationThat()
        .hasLowCardinalityKeyValue("outcome", "call_failed")
        .hasBeenStopped();
  }

  private FirebaseFcmClient newClient() {
    return new FirebaseFcmClient(firebaseMessaging, observationRegistry, meterRegistry);
  }

  private double result(String outcome) {
    return meterRegistry
        .get("momens.notification.push.fcm.results")
        .tag("outcome", outcome)
        .counter()
        .count();
  }

  private static BatchResponse batchOfSuccess(int size) {
    BatchResponse batch = mock(BatchResponse.class);
    when(batch.getResponses()).thenReturn(Collections.nCopies(size, FcmTestResponses.success()));
    return batch;
  }
}
