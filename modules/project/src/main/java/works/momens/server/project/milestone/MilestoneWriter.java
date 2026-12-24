package works.momens.server.project.milestone;

import java.util.UUID;

/** milestone aggregate의 MCP용 쓰기 계약입니다. 인증과 입력 표면별 정규화는 호출하는 쪽이 담당합니다. */
public interface MilestoneWriter {

  MilestoneDetail create(CreateMilestoneCommand command);

  MilestoneDetail update(UpdateMilestoneCommand command);

  void delete(UUID milestoneId, Long version);

  /**
   * 연결된 컨텍스트가 바뀐 것을 마일스톤의 수정으로 기록합니다. 호출자의 트랜잭션에 참여합니다.
   *
   * <p>{@code updated_at}만 갱신하고 {@code version}은 올리지 않습니다. 태스크의 {@code markContextChanged}와 같습니다.
   */
  void markContextChanged(UUID milestoneId);
}
