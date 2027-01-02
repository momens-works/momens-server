package works.momens.server.signal;

import java.time.Instant;
import java.util.List;

/**
 * 처리 상태별 Signal 목록의 커서 페이지 한 장. 두 개수는 조회한 상태, type 조건, 페이지에 관계없이 프로젝트 전체를 셉니다.
 *
 * @param nextCursor 다음 페이지를 여는 커서. 다음 페이지가 없으면 null입니다. 호출하는 쪽은 내용을 해석하지 않습니다.
 */
public record SignalListPage(
    List<Item> items, String nextCursor, long unprocessedCount, long reviewedCount) {

  /**
   * @param createdAt 목록의 정렬 기준인 생성 시각
   * @param sources 근거의 출처를 표시 순서대로 중복 없이 담습니다.
   * @param evidenceCount 상세 조회가 반환하는 근거 수와 같습니다.
   */
  public record Item(
      SignalSummary summary, Instant createdAt, List<String> sources, int evidenceCount) {}
}
