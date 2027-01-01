/**
 * 모바일 앱의 인증 엔드포인트를 담당합니다.
 *
 * <p>인증 로직과 토큰 정책은 auth 모듈에서 관리하며, 이 패키지는 인증 처리를 {@link
 * works.momens.server.auth.MobileAuthService}에 위임합니다. 로그아웃 시 세션 종료와 notification 모듈의 푸시 연결 해제를 하나의
 * 트랜잭션으로 처리합니다.
 */
@ApplicationModule
package works.momens.server.mobile.auth;

import org.springframework.modulith.ApplicationModule;
