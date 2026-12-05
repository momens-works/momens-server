package works.momens.server.minsu;

public interface SignalDigestGenerator {

  /**
   * 해당 일자의 시그널을 바탕으로 요약 문단 생성 요청을 접수합니다. 기능이 비활성화되었거나 요약 대상 시간 범위가 종료된 경우에는 요청을 처리하지 않습니다.
   *
   * <p>접수에 실패한 요청을 다시 처리할 수 있도록 생성 요청 접수와 호출자의 처리 상태 갱신은 동일한 트랜잭션에서 커밋되어야 합니다.
   */
  void enroll(SignalDigestInput input);
}
