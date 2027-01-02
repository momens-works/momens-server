package works.momens.server.signal.consume;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 시그널 생성 이벤트에 따른 Minsu 작업 요청을 주기적으로 처리합니다. 생성 기능의 활성화 여부는 생성 책임을 가진 minsu 모듈에서 판단합니다. */
@Slf4j
@Component
@RequiredArgsConstructor
class SignalMinsuEnrollmentScheduler {

  private final SignalCreatedMinsuEnroller enroller;

  @Scheduled(fixedDelayString = "1s")
  void poll() {
    try {
      enroller.enroll();
    } catch (RuntimeException e) {
      log.error("시그널 생성 이벤트에 따른 Minsu 작업 요청 처리 실패", e);
    }
  }
}
