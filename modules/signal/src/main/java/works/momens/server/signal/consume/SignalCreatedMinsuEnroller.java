package works.momens.server.signal.consume;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.minsu.SignalDigestGenerator;
import works.momens.server.minsu.SignalDigestInput;
import works.momens.server.minsu.SignalUrgencyEvaluator;
import works.momens.server.minsu.SignalUrgencyInput;
import works.momens.server.outbox.OutboxEventReader;
import works.momens.server.outbox.OutboxEventView;
import works.momens.server.signal.BriefDay;
import works.momens.server.signal.SignalReader;

/**
 * 시그널 생성 이벤트를 소비하여 해당 기준일의 요약 문단 생성(ADR-0026)과 시그널의 시급도 평가(ADR-0028)를 요청합니다.
 *
 * <p>생성 요청이 유실되지 않도록 요청 접수와 이벤트 소비 위치 갱신의 원자성을 보장합니다. 접수에 실패한 이벤트는 이후 다시 처리할 수 있도록 소비 위치를 유지합니다. 최초
 * 소비를 시작하기 이전에 누적된 이벤트는 소급하여 처리하지 않습니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class SignalCreatedMinsuEnroller {

  // 저장된 소비 위치의 키입니다. 이름을 바꾸면 최신 위치에서 새로 시작해 아직 소비하지 않은 이벤트를 건너뜁니다.
  static final String CONSUMER_NAME = "signal_created_digest";
  static final String EVENT_SIGNAL_CREATED = "signal.created";
  static final Duration SAFETY_LAG = Duration.ofSeconds(2);
  private static final int BATCH_SIZE = 100;
  private static final ZoneId ZONE = ZoneId.of(BriefDay.ZONE_ID);

  private final SignalConsumerOffsetRepository offsetRepository;
  private final OutboxEventReader outboxEventReader;
  private final SignalReader signalReader;
  private final SignalDigestGenerator signalDigestGenerator;
  private final SignalUrgencyEvaluator signalUrgencyEvaluator;

  @Transactional
  public void enroll() {
    SignalConsumerOffset offset = lockOrSeed();
    List<OutboxEventView> events =
        outboxEventReader.readAfter(offset.getLastOutboxId(), SAFETY_LAG, BATCH_SIZE);
    if (events.isEmpty()) {
      return;
    }
    List<SignalReader.Snapshot> signals =
        events.stream()
            .filter(event -> EVENT_SIGNAL_CREATED.equals(event.eventType()))
            .map(this::findSignal)
            .flatMap(Optional::stream)
            .toList();
    signals.forEach(this::enrollUrgency);
    // 동일한 요약 대상에 대한 불필요한 조회와 생성 요청 접수를 방지하기 위해
    // 한 번의 이벤트 소비 과정에서는 프로젝트와 기준일이 같은 대상을 한 번만 접수합니다.
    signals.stream().map(DigestTarget::of).distinct().forEach(this::enrollDay);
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

  private Optional<SignalReader.Snapshot> findSignal(OutboxEventView event) {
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
    return signal;
  }

  private void enrollUrgency(SignalReader.Snapshot signal) {
    List<SignalUrgencyInput.Evidence> evidence =
        signalReader.findDraftEvidence(signal.id()).stream()
            .map(item ->
                new SignalUrgencyInput.Evidence(item.target(), item.change(), item.impact()))
            .toList();
    signalUrgencyEvaluator.enroll(
        new SignalUrgencyInput(
            signal.workspaceId(),
            signal.id(),
            new SignalUrgencyInput.Signal(
                signal.createdAt().atZone(ZONE).toOffsetDateTime(),
                signal.type(),
                signal.title(),
                signal.description(),
                signal.impact(),
                evidence)));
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
    log.info(
        "시그널 요약 문단 생성 요청 접수 projectId={} coveredFrom={} signals={}",
        target.projectId(),
        range.from(),
        signals.size());
  }

  private record DigestTarget(UUID workspaceId, UUID projectId, BriefDay.Range range) {

    static DigestTarget of(SignalReader.Snapshot signal) {
      return new DigestTarget(
          signal.workspaceId(),
          signal.projectId(),
          BriefDay.rangeOf(BriefDay.dateOf(signal.createdAt())));
    }
  }
}
