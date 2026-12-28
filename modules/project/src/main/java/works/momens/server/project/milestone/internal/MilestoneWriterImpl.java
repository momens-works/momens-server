package works.momens.server.project.milestone.internal;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import works.momens.server.common.api.BusinessException;
import works.momens.server.common.api.CommonErrorCode;
import works.momens.server.common.api.ExpectedVersion;
import works.momens.server.common.api.FieldValidationException;
import works.momens.server.project.milestone.CreateMilestoneCommand;
import works.momens.server.project.milestone.MilestoneDetail;
import works.momens.server.project.milestone.MilestoneHealthStatus;
import works.momens.server.project.milestone.MilestoneStatus;
import works.momens.server.project.milestone.MilestoneWriter;
import works.momens.server.project.milestone.UpdateMilestoneCommand;

@Service
@RequiredArgsConstructor
class MilestoneWriterImpl implements MilestoneWriter {

  private static final String FIELD_HEALTH_STATUS = "health_status";
  private static final String FIELD_PROGRESS = "progress";
  private static final String FIELD_STATUS = "status";

  private final MilestoneRepository milestoneRepository;
  private final MilestoneOwnerRepository milestoneOwnerRepository;
  private final MilestoneOwnerMembershipChecker ownerMembershipChecker;

  @Override
  @Transactional
  public MilestoneDetail create(CreateMilestoneCommand command) {
    if (command.name() == null || command.name().isEmpty()) {
      throw FieldValidationException.forField("name");
    }
    List<UUID> ownerUserIds = resolveOwnerUserIds(command);
    ownerMembershipChecker.requireWorkspaceMembers(command.workspaceId(), ownerUserIds);

    Milestone milestone =
        milestoneRepository.saveAndFlush(
            Milestone.builder()
                .projectId(command.projectId())
                .name(command.name())
                .description(emptyToNull(command.description()))
                .targetDate(command.targetDate())
                .healthStatus(healthStatusOf(command.healthStatus()))
                .progress(progressOf(command.progress()))
                .summary(emptyToNull(command.summary()))
                .lastContextAt(command.lastContextAt())
                .build());
    milestoneOwnerRepository.saveAll(
        ownerUserIds.stream()
            .map(ownerId -> MilestoneOwner.of(milestone.getId(), ownerId))
            .toList());

    return MilestoneDetailMapper.toDetail(milestone, ownerUserIds);
  }

  @Override
  @Transactional
  public MilestoneDetail update(UpdateMilestoneCommand command) {
    Milestone milestone = findMilestone(command.milestoneId());
    ExpectedVersion.check(command.version(), milestone.getVersion());
    if (command.healthStatus() != null && !command.healthStatus().isEmpty()) {
      MilestoneHealthStatus.from(command.healthStatus())
          .orElseThrow(() -> FieldValidationException.forField(FIELD_HEALTH_STATUS));
    }
    if (command.status() != null && !command.status().isEmpty()) {
      MilestoneStatus.from(command.status())
          .orElseThrow(() -> FieldValidationException.forField(FIELD_STATUS));
    }
    if (command.progress() != null && (command.progress() < 0 || command.progress() > 100)) {
      throw FieldValidationException.forField(FIELD_PROGRESS);
    }

    milestone.update(
        command.name(),
        emptyToNull(command.description()),
        command.descriptionSet(),
        command.status(),
        command.targetDate(),
        command.targetDateSet(),
        command.healthStatus(),
        command.progress(),
        emptyToNull(command.summary()),
        command.summarySet());
    milestoneRepository.saveAndFlush(milestone);
    return MilestoneDetailMapper.toDetail(milestone, ownerUserIds(milestone.getId()));
  }

  @Override
  @Transactional
  public MilestoneDetail changeOwners(
      UUID milestoneId, UUID workspaceId, List<UUID> ownerUserIds, Long version) {
    Milestone milestone = findMilestone(milestoneId);
    ExpectedVersion.check(version, milestone.getVersion());
    ownerMembershipChecker.requireWorkspaceMembers(workspaceId, ownerUserIds);

    List<MilestoneOwner> current =
        milestoneOwnerRepository.findByMilestoneIdInOrderByCreatedAtAscOwnerUserIdAsc(
            List.of(milestoneId));
    Set<UUID> requestedIds = Set.copyOf(ownerUserIds);
    Set<UUID> addedIds = new HashSet<>(requestedIds);
    current.forEach(owner -> addedIds.remove(owner.getOwnerUserId()));
    List<MilestoneOwner> removed =
        current.stream().filter(owner -> !requestedIds.contains(owner.getOwnerUserId())).toList();

    if (!addedIds.isEmpty() || !removed.isEmpty()) {
      milestone.ownersChanged();
      // 소유자 행보다 먼저 저장해야, 겹친 요청이 소유자 중복 키 오류가 아니라 version 충돌로 실패합니다.
      milestoneRepository.saveAndFlush(milestone);
      milestoneOwnerRepository.deleteAll(removed);
      milestoneOwnerRepository.saveAll(
          addedIds.stream().map(ownerId -> MilestoneOwner.of(milestoneId, ownerId)).toList());
      milestoneOwnerRepository.flush();
    }
    return MilestoneDetailMapper.toDetail(milestone, ownerUserIds(milestoneId));
  }

  @Override
  @Transactional
  public void delete(UUID milestoneId, Long version) {
    Milestone milestone = findMilestone(milestoneId);
    ExpectedVersion.check(version, milestone.getVersion());
    milestone.delete();
  }

  private Milestone findMilestone(UUID milestoneId) {
    return milestoneRepository
        .findForMutation(milestoneId)
        .orElseThrow(() ->
            new BusinessException(
                CommonErrorCode.COMMON_NOT_FOUND, Map.of("milestone_id", milestoneId.toString())));
  }

  private List<UUID> ownerUserIds(UUID milestoneId) {
    return milestoneOwnerRepository
        .findByMilestoneIdInOrderByCreatedAtAscOwnerUserIdAsc(List.of(milestoneId))
        .stream()
        .map(MilestoneOwner::getOwnerUserId)
        .toList();
  }

  private static List<UUID> resolveOwnerUserIds(CreateMilestoneCommand command) {
    List<UUID> requested = command.ownerUserIds();
    return requested == null || requested.isEmpty()
        ? List.of(command.requesterId())
        : List.copyOf(requested);
  }

  private static String healthStatusOf(MilestoneHealthStatus requested) {
    return (requested == null ? MilestoneHealthStatus.PLANNED : requested).value();
  }

  private static int progressOf(Integer requested) {
    if (requested == null) {
      return 0;
    }
    if (requested < 0 || requested > 100) {
      throw FieldValidationException.forField(FIELD_PROGRESS);
    }
    return requested;
  }

  private static String emptyToNull(String value) {
    return value == null || value.isEmpty() ? null : value;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void markContextChanged(UUID milestoneId) {
    milestoneRepository.touchUpdatedAt(milestoneId, Instant.now());
  }
}
