package works.momens.server.minsu.digest;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("momens.minsu.signal-digest")
record MinsuSignalDigestProperties(
    @DefaultValue("false") boolean enabled, @DefaultValue Execution execution) {

  record Execution(
      @DefaultValue("20s") Duration providerTimeout,
      @DefaultValue("30s") Duration attemptTimeout,
      @DefaultValue("60s") Duration lease,
      @DefaultValue("4") int maxAttempts,
      @DefaultValue({"10s", "30s", "2m"}) List<Duration> backoffs,
      @DefaultValue("4") int concurrency) {

    private static final String PREFIX = "momens.minsu.signal-digest.execution.";
    private static final Duration MIN_SDK_TIMEOUT = Duration.ofMillis(1);
    private static final Duration MAX_SDK_TIMEOUT = Duration.ofMillis(Integer.MAX_VALUE);

    Execution {
      backoffs = List.copyOf(backoffs);
      requireSdkRange(providerTimeout, "provider-timeout");
      requireSdkRange(attemptTimeout, "attempt-timeout");
      requirePositive(lease, "lease");
      if (providerTimeout.compareTo(attemptTimeout) >= 0) {
        throw new IllegalArgumentException(PREFIX + "provider-timeout은 attempt-timeout보다 작아야 합니다");
      }
      if (attemptTimeout.compareTo(lease) >= 0) {
        throw new IllegalArgumentException(PREFIX + "attempt-timeout은 lease보다 작아야 합니다");
      }
      if (maxAttempts < 1) {
        throw new IllegalArgumentException(PREFIX + "max-attempts는 1 이상이어야 합니다");
      }
      if (concurrency < 1) {
        throw new IllegalArgumentException(PREFIX + "concurrency는 1 이상이어야 합니다");
      }
      if (maxAttempts > 1 && backoffs.isEmpty()) {
        throw new IllegalArgumentException(PREFIX + "backoffs는 재시도가 있으면 비어 있을 수 없습니다");
      }
      backoffs.forEach(backoff -> requirePositive(backoff, "backoffs"));
    }

    Duration lastBackoff() {
      return backoffs.isEmpty() ? Duration.ZERO : backoffs.get(backoffs.size() - 1);
    }

    Duration backoffFor(int attemptCount) {
      int index = Math.min(Math.max(attemptCount - 1, 0), backoffs.size() - 1);
      return backoffs.get(index);
    }

    private static void requirePositive(Duration value, String key) {
      if (value.isNegative() || value.isZero()) {
        throw new IllegalArgumentException(PREFIX + key + "은 0보다 커야 합니다");
      }
    }

    private static void requireSdkRange(Duration value, String key) {
      if (value.compareTo(MIN_SDK_TIMEOUT) < 0 || value.compareTo(MAX_SDK_TIMEOUT) > 0) {
        throw new IllegalArgumentException(
            PREFIX + key + "은 1ms 이상 " + MAX_SDK_TIMEOUT.toMillis() + "ms 이하여야 합니다");
      }
    }
  }
}
