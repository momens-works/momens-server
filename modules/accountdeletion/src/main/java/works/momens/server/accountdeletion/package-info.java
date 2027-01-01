/**
 * 회원 탈퇴의 실행 순서와 트랜잭션을 소유하며 자체 테이블과 정책은 두지 않습니다.
 *
 * <p>user·auth·workspace·project·mcp·notification의 public API를 같은 트랜잭션으로 묶습니다.
 */
package works.momens.server.accountdeletion;
