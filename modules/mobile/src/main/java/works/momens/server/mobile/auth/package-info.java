/**
 * 모바일 앱의 인증 엔드포인트를 담당합니다.
 *
 * <p>인증 로직과 토큰 정책은 auth 모듈이 소유하고, 이 패키지는 {@link works.momens.server.auth.MobileAuthService}에 위임하는
 * 얇은 Controller와 요청·응답 DTO만 둡니다.
 */
@ApplicationModule
package works.momens.server.mobile.auth;

import org.springframework.modulith.ApplicationModule;
