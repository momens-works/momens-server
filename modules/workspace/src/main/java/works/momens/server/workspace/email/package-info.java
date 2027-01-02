/**
 * 워크스페이스 초대 이메일 발송 하위 도메인입니다.
 *
 * <p>{@code workspace} 모듈에서 외부 이메일 서비스와의 연동 경계와 이메일 본문 템플릿을 분리합니다. 초대 하위 도메인에는 {@link
 * works.momens.server.workspace.email.InvitationEmailSender}, {@link
 * works.momens.server.workspace.email.InvitationEmail}, {@link
 * works.momens.server.workspace.email.InvitationVerificationCodeEmail} 계약만 공개합니다. 메일 발송 방식과 템플릿 구현은
 * 패키지 내부에서 관리합니다.
 */
@ApplicationModule
package works.momens.server.workspace.email;

import org.springframework.modulith.ApplicationModule;
