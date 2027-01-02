package works.momens.server.minsu;

public interface SignalUrgencyEvaluator {

  /**
   * Signal의 시급도 평가를 접수합니다. Signal마다 한 번만 평가하며, 기능이 비활성화된 경우에는 접수하지 않습니다.
   *
   * <p>접수에 실패한 요청을 다시 처리할 수 있도록 접수와 호출자의 처리 상태 갱신은 동일한 트랜잭션에서 커밋되어야 합니다.
   */
  void enroll(SignalUrgencyInput input);
}
