package works.momens.server.notification.dispatch;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import works.momens.server.notification.fcm.FcmClient;
import works.momens.server.notification.fcm.PushMessage;
import works.momens.server.outbox.OutboxEventReader;
import works.momens.server.project.core.ProjectReader;
import works.momens.server.signal.SignalReader;
import works.momens.server.workspace.membership.WorkspaceMembershipReader;

/**
 * 클레임된 delivery를 FCM으로 발송하는 발송기.
 *
 * <p>클레임(DB 트랜잭션)과 FCM 호출(트랜잭션 밖)을 분리하고, event 단위로 저장된 Signal·Project를 hydrate해 push 문구와 data
 * payload를 만든다. 서버는 프로젝트명과 Signal 제목을 임의로 자르지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class PushSender {

  private static final int CLAIM_BATCH_SIZE = 100;
  private static final int MAX_ROUNDS_PER_PASS = 10;

  private final PushDeliveryLedger pushDeliveryLedger;
  private final OutboxEventReader outboxEventReader;
  private final SignalReader signalReader;
  private final ProjectReader projectReader;
  private final FcmClient fcmClient;
  private final WorkspaceMembershipReader workspaceMembershipReader;

  public void runSendPass() {
    for (int round = 0; round < MAX_ROUNDS_PER_PASS; round++) {
      List<ClaimedPushDelivery> claims = pushDeliveryLedger.claimDue(CLAIM_BATCH_SIZE);
      if (claims.isEmpty()) {
        return;
      }
      claims.stream()
          .collect(
              Collectors.groupingBy(
                  ClaimedPushDelivery::outboxEventId, LinkedHashMap::new, Collectors.toList()))
          .forEach(this::sendEventGroup);
    }
  }

  private void sendEventGroup(long outboxEventId, List<ClaimedPushDelivery> claims) {
    Optional<EventPush> push = buildPush(outboxEventId);
    if (push.isEmpty()) {
      log.warn(
          "발송 시점에 event 본문을 hydrate할 수 없어 delivery를 종결 outboxEventId={} devices={}",
          outboxEventId,
          claims.size());
      pushDeliveryLedger.cancelAll(claims, PushDeliveryLedger.CATEGORY_EVENT_UNAVAILABLE);
      return;
    }
    // 수신자는 큐에 넣을 때 정해지므로, 그 뒤 멤버십이 끝난 사용자에게 워크스페이스 내용을 보내지 않도록 발송 직전에 다시 확인한다.
    Set<UUID> members =
        Set.copyOf(workspaceMembershipReader.listMemberUserIds(push.get().workspaceId()));
    Map<Boolean, List<ClaimedPushDelivery>> byMembership =
        claims.stream()
            .collect(Collectors.partitioningBy(claim -> members.contains(claim.targetUserId())));
    if (!byMembership.get(false).isEmpty()) {
      pushDeliveryLedger.cancelAll(
          byMembership.get(false), PushDeliveryLedger.CATEGORY_RECIPIENT_NOT_MEMBER);
    }
    if (byMembership.get(true).isEmpty()) {
      return;
    }
    List<ClaimedPushDelivery> renewedClaims = pushDeliveryLedger.renewLease(byMembership.get(true));
    if (renewedClaims.isEmpty()) {
      return;
    }
    List<String> tokens =
        renewedClaims.stream().map(ClaimedPushDelivery::fcmRegistrationToken).toList();
    List<FcmClient.FcmSendResponse> results = fcmClient.send(tokens, push.get().message());
    pushDeliveryLedger.record(renewedClaims, results);
    log.info(
        "signal push 발송 시도 outboxEventId={} devices={} sent={}",
        outboxEventId,
        renewedClaims.size(),
        results.stream().filter(r -> r.result() == FcmClient.FcmSendResult.SENT).count());
  }

  private Optional<EventPush> buildPush(long outboxEventId) {
    return outboxEventReader
        .findById(outboxEventId)
        .flatMap(event -> signalReader.findLive(UUID.fromString(event.aggregateId())))
        .flatMap(signal ->
            projectReader
                .findSnapshot(signal.projectId())
                .map(project ->
                    new EventPush(
                        signal.workspaceId(),
                        new PushMessage(
                            project.name() + "에 새 시그널이 발견되었습니다.",
                            signal.title(),
                            Map.of(
                                "notification_type", "signal_created",
                                "destination", "signal_detail",
                                "signal_id", signal.id().toString(),
                                "project_id", signal.projectId().toString(),
                                "workspace_id", signal.workspaceId().toString())))));
  }

  private record EventPush(UUID workspaceId, PushMessage message) {}
}
