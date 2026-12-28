package works.momens.server.project.milestone;

import java.util.List;
import java.util.UUID;

/** milestone aggregate의 쓰기 계약입니다. 인증과 입력 표면별 정규화는 호출하는 쪽이 담당합니다. */
public interface MilestoneWriter {

  MilestoneDetail create(CreateMilestoneCommand command);

  MilestoneDetail update(UpdateMilestoneCommand command);

  /**
   * 마일스톤의 소유자 목록을 전달한 목록으로 교체합니다.
   *
   * <p>목록의 모든 사용자가 {@code workspaceId}의 멤버여야 합니다. 기존 소유자라도 워크스페이스를 떠났으면 다시 지정할 수 없습니다. 목록이 그대로면
   * {@code version}과 {@code updated_at}을 바꾸지 않습니다.
   *
   * @param workspaceId 호출하는 쪽이 권한을 확인하면서 확정한 워크스페이스입니다.
   */
  MilestoneDetail changeOwners(
      UUID milestoneId, UUID workspaceId, List<UUID> ownerUserIds, Long version);

  void delete(UUID milestoneId, Long version);

  /**
   * 연결된 컨텍스트가 바뀐 것을 마일스톤의 수정으로 기록합니다. 호출자의 트랜잭션에 참여합니다.
   *
   * <p>{@code updated_at}만 갱신하고 {@code version}은 올리지 않습니다. 태스크의 {@code markContextChanged}와 같습니다.
   */
  void markContextChanged(UUID milestoneId);
}
