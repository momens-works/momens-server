package works.momens.server.minsu.llm;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 원장 기반 비동기 LLM 호출의 한 번의 시도와 재시도 정책.
 *
 * <p>각 기능의 설정 아래 {@code execution} 키로 바인딩한다. 바인딩 실패 메시지에는 Spring이 설정 경로를 붙이므로 여기서는 하위 키 이름만 적는다.
 *
 * <p>값은 모두 <b>잠정값</b>이다. 근거가 되는 실측은 동기 경로의 8초(MOM-0806) 하나뿐이고 그 값은 원탭 action의 사용자 체감 기준이라 비동기의 근거가
 * 되지 못한다. 실제 재측정은 MOM-0824이며 그때까지는 <b>넉넉한 쪽</b>으로 잡았다. 값이 짧으면 정상 호출이 잘려 재시도로 낭비되고 {@code
 * retry_exhausted}가 올라 측정 자체가 오염되는 반면, 길면 생성 중 상태가 길어질 뿐이다.
 *
 * <p>{@code providerTimeout}과 {@code attemptTimeout}이 둘 다 필요한 이유는 SDK timeout이 호출 전체를 덮지 못하기 때문이다.
 * {@code HttpOptions.timeout}은 OkHttp {@code Call} 구간에만 걸리고 ADC 탐색·client 생성·token refresh는 그 밖이다.
 * 전자는 요청별 {@code httpOptions}로 SDK에 걸고, 후자는 시도 전체를 감싸는 wall-clock 상한이다({@link LlmAttemptExecutor}).
 *
 * <p>lease 갱신은 두지 않는다. lease를 비동기 timeout보다 충분히 크게 잡아야 하며 {@code attemptTimeout}의 두 배인 lease가 그것을
 * 충족한다. {@code notification}의 {@code renewLease}는 event 그룹 단위 배치 발송이라 claim과 발송 사이가 벌어지기 때문에 필요했고,
 * minsu는 건당 실행이라 그 간격이 없다.
 *
 * @param providerTimeout SDK에 거는 호출 구간 timeout. 동기 경로의 {@code momens.minsu.llm.timeout}과 별도 키다
 * @param attemptTimeout ADC 탐색·client 생성·token refresh·provider 호출을 모두 감싸는 시도 전체의 wall-clock 상한
 * @param lease claim 소유권 만료까지의 시간. 정상 실행 중 만료가 일어나지 않도록 attempt 상한보다 커야 한다
 * @param maxAttempts 최초 시도를 포함한 총 시도 횟수. 도달하면 {@code retry_exhausted}로 닫는다
 * @param backoffs 실패 후 재시도까지의 대기. {@code push_deliveries}와 같이 마지막 값으로 clamp한다
 * @param concurrency 동시 실행 슬롯 수. 취소되지 않는 호출이 묶을 수 있는 슬롯의 상한이기도 하다
 */
public record LlmExecutionProperties(
    @DefaultValue("20s") Duration providerTimeout,
    @DefaultValue("30s") Duration attemptTimeout,
    @DefaultValue("60s") Duration lease,
    @DefaultValue("4") int maxAttempts,
    @DefaultValue({"10s", "30s", "2m"}) List<Duration> backoffs,
    @DefaultValue("4") int concurrency) {

  /** {@code HttpOptions.timeout}이 밀리초 {@code int}라 이 범위를 벗어나면 SDK로 옮길 수 없다. */
  private static final Duration MIN_SDK_TIMEOUT = Duration.ofMillis(1);

  private static final Duration MAX_SDK_TIMEOUT = Duration.ofMillis(Integer.MAX_VALUE);

  public LlmExecutionProperties {
    backoffs = List.copyOf(backoffs);
    // provider-timeout은 SDK로 나가므로 동기 경로와 같은 범위를 요구한다(LlmConfigStatus).
    // 1ms 미만이면 밀리초 변환에서 0이 되고, 상한을 넘으면 int 변환이 실행 시점에 터진다. 후자는
    // PROVIDER_ERROR로 분류돼 무효한 설정으로 claim·재시도를 반복하는데, 이는 "설정이 무효하면
    // claim하지 않는다"는 규칙과 정면으로 어긋난다. 값이 잘못됐다는 사실은 부팅에서 알아야 한다.
    requireSdkRange(providerTimeout, "provider-timeout");
    requireSdkRange(attemptTimeout, "attempt-timeout");
    requirePositive(lease, "lease");
    // SDK timeout이 wall-clock 상한 이상이면 상한이 먼저 터져 호출을 버리는데, 버려진 호출은 취소되지
    // 않고 슬롯을 계속 점유한다. 같은 값도 막는 이유는 그 경계에서 어느 쪽이 먼저 터질지가
    // 스케줄링에 달리기 때문이다. SDK가 확실히 먼저 끊어야 슬롯이 정상적으로 반환된다.
    if (providerTimeout.compareTo(attemptTimeout) >= 0) {
      throw new IllegalArgumentException("provider-timeout은 attempt-timeout보다 작아야 합니다");
    }
    // timeout 부등식의 첫 구간. attempt 상한이 lease보다 길면 정상 실행 중에 lease가 만료돼 다른 worker가
    // 같은 작업을 중복 호출한다.
    if (attemptTimeout.compareTo(lease) >= 0) {
      throw new IllegalArgumentException("attempt-timeout은 lease보다 작아야 합니다");
    }
    if (maxAttempts < 1) {
      throw new IllegalArgumentException("max-attempts는 1 이상이어야 합니다");
    }
    if (concurrency < 1) {
      throw new IllegalArgumentException("concurrency는 1 이상이어야 합니다");
    }
    // 재시도가 있으면 대기도 있어야 한다. 비어 있으면 백오프 조회가 실패 기록 시점에 터지는데, 그때는
    // 이미 claim을 보유한 상태라 그 실패가 lease 만료 회수로만 드러난다.
    if (maxAttempts > 1 && backoffs.isEmpty()) {
      throw new IllegalArgumentException("backoffs는 재시도가 있으면 비어 있을 수 없습니다");
    }
    // 0 이하인 백오프는 즉시 재시도가 되어 실패하는 작업이 상한까지 provider를 연달아 때린다.
    // 백오프를 둔 이유가 사라지는데도 동작 자체는 정상으로 보여 관측에서만 드러난다.
    backoffs.forEach(backoff -> requirePositive(backoff, "backoffs"));
  }

  /** 방금 기록한 시도 횟수에 대응하는 재시도 대기. 목록보다 시도가 많으면 마지막 값을 반복한다. */
  public Duration backoffFor(int attemptCount) {
    int index = Math.min(Math.max(attemptCount - 1, 0), backoffs.size() - 1);
    return backoffs.get(index);
  }

  /** 목록의 마지막 재시도 대기. 목록이 비어 있으면 0이다. */
  public Duration lastBackoff() {
    return backoffs.isEmpty() ? Duration.ZERO : backoffs.get(backoffs.size() - 1);
  }

  private static void requirePositive(Duration value, String key) {
    if (value.isNegative() || value.isZero()) {
      throw new IllegalArgumentException(key + "은 0보다 커야 합니다");
    }
  }

  /** SDK가 받는 밀리초 {@code int}로 손실 없이 옮길 수 있는 범위. 동기 경로의 검증과 같은 값이다. */
  private static void requireSdkRange(Duration value, String key) {
    if (value.compareTo(MIN_SDK_TIMEOUT) < 0 || value.compareTo(MAX_SDK_TIMEOUT) > 0) {
      throw new IllegalArgumentException(
          key + "은 1ms 이상 " + MAX_SDK_TIMEOUT.toMillis() + "ms 이하여야 합니다");
    }
  }
}
