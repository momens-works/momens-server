package works.momens.server.signal.consume;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.minsu.SignalDigestGenerator;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.outbox.OutboxEventReader;
import works.momens.server.outbox.OutboxEventView;
import works.momens.server.signal.BriefDay;
import works.momens.server.signal.SignalReader;

/**
 * 시그널 생성 이벤트를 소비하여 해당 기준일의 요약 문단 생성을 요청합니다(ADR-0026).
 *
 * <p>생성 요청이 유실되지 않도록 요청 접수와 이벤트 소비 위치 갱신의 원자성을 보장합니다. 접수에 실패한 이벤트는 이후 다시 처리할 수 있도록 소비 위치를 유지합니다. 최초
 * 소비를 시작하기 이전에 누적된 이벤트는 요약 문단 생성 대상으로 소급하여 처리하지 않습니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class SignalCreatedDigestEnroller {

  static final String CONSUMER_NAME = "signal_created_digest";
  static final String EVENT_SIGNAL_CREATED = "signal.created";
  static final Duration SAFETY_LAG = Duration.ofSeconds(2);
  private static final int BATCH_SIZE = 100;
  // 여러 요약 대상의 생성 요청을 동시에 처리할 때 교착 상태가 발생하지 않도록 일관된 순서로 접수합니다.
  private static final Comparator<DigestTarget> ENROLL_ORDER =
      Comparator.comparing(DigestTarget::projectId).thenComparing(target -> target.range().from());

  private final SignalConsumerOffsetRepository offsetRepository;
  private final OutboxEventReader outboxEventReader;
  private final SignalReader signalReader;
  private final SignalDigestGenerator signalDigestGenerator;

  @Transactional
  public void enroll() {
    SignalConsumerOffset offset = lockOrSeed();
    List<OutboxEventView> events =
        outboxEventReader.readAfter(offset.getLastOutboxId(), SAFETY_LAG, BATCH_SIZE);
    if (events.isEmpty()) {
      return;
    }
    // 동일한 요약 대상에 대한 불필요한 재생성을 방지하기 위해 한 번의 이벤트 소비 과정에서는 프로젝트와 기준일이 같은 생성 요청을 한 번만 접수합니다.
    events.stream()
        .filter(event -> EVENT_SIGNAL_CREATED.equals(event.eventType()))
        .map(this::findTarget)
        .flatMap(Optional::stream)
        .distinct()
        .sorted(ENROLL_ORDER)
        .forEach(this::enrollDay);
    offset.advanceTo(events.getLast().id());
  }

  private SignalConsumerOffset lockOrSeed() {
    return offsetRepository
        .lockByName(CONSUMER_NAME)
        .orElseGet(() -> {
          offsetRepository.seedIgnoringConflict(
              CONSUMER_NAME, outboxEventReader.latestIdBefore(SAFETY_LAG));
          return offsetRepository.lockByName(CONSUMER_NAME).orElseThrow();
        });
  }

  private Optional<DigestTarget> findTarget(OutboxEventView event) {
    UUID signalId;
    try {
      signalId = UUID.fromString(event.aggregateId());
    } catch (IllegalArgumentException e) {
      log.warn(
          "signal.created aggregateId가 UUID 형식이 아니라 건너뜀 outboxEventId={} aggregateId={}",
          event.id(),
          event.aggregateId());
      return Optional.empty();
    }
    Optional<SignalReader.Snapshot> signal = signalReader.findLive(signalId);
    if (signal.isEmpty()) {
      log.warn(
          "signal.created에 해당하는 Signal이 없어 건너뜀 outboxEventId={} signalId={}", event.id(), signalId);
    }
    return signal.map(snapshot ->
        new DigestTarget(
            snapshot.workspaceId(),
            snapshot.projectId(),
            BriefDay.rangeOf(BriefDay.dateOf(snapshot.createdAt()))));
  }

  private void enrollDay(DigestTarget target) {
    BriefDay.Range range = target.range();
    List<SignalDigestInput.Signal> signals =
        signalReader
            .findLiveByCreatedRange(target.projectId(), range.from(), range.toExclusive())
            .stream()
            .map(signal ->
                new SignalDigestInput.Signal(
                    signal.type(), signal.title(), signal.description(), signal.impact()))
            .toList();
    signalDigestGenerator.enroll(
        new SignalDigestInput(
            target.workspaceId(), target.projectId(), range.from(), range.toExclusive(), signals));
  }

  private record DigestTarget(UUID workspaceId, UUID projectId, BriefDay.Range range) {}
}
