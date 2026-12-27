package works.momens.server.auth;

import java.util.Optional;
import java.util.UUID;
import works.momens.server.common.api.CommonErrorCode;

/**
 * 모바일 인증 public API. 토큰을 Bearer로 전송하는 클라이언트가 쓰며, 전송수단만 다를 뿐 발급·회전 코어는 웹과 같습니다(ADR-0003).
 *
 * <p>인증 실패는 {@link AuthErrorCode}의 {@code BusinessException}으로 전파되며, 표면 모듈은 이를 잡지 않고 공통 예외 핸들러가
 * Standard 에러 body로 변환합니다.
 */
public interface MobileAuthService {

  /**
   * Google ID 토큰을 검증하고 MOBILE 세션 토큰을 발급합니다. 토큰이 유효하지 않으면 {@link
   * AuthErrorCode#AUTH_GOOGLE_TOKEN_INVALID}입니다.
   */
  AuthTokens loginWithGoogleToken(String idToken, String device);

  /**
   * Apple 인증 정보를 검증하고 MOBILE 세션 토큰을 발급합니다. 유효하지 않은 인증 정보는 {@link
   * AuthErrorCode#AUTH_APPLE_TOKEN_INVALID}로 거부합니다.
   *
   * <p>회원 탈퇴에 필요한 Apple refresh token이 정상적으로 저장된 경우에만 세션을 발급합니다. 로그인 과정에서 일부 작업이 실패하더라도 동일한 Apple
   * 계정으로 다시 로그인하면 기존 계정을 사용하며, 계정이 중복 생성되지 않습니다.
   */
  AuthTokens loginWithAppleToken(AppleLoginCommand command);

  /**
   * refresh token을 회전합니다. 무효·폐기된 토큰은 {@link AuthErrorCode#AUTH_REFRESH_TOKEN_INVALID}, 탈퇴한 사용자의 토큰은
   * {@link CommonErrorCode#AUTH_ACCOUNT_DELETED}입니다.
   */
  AuthTokens refresh(String refreshToken);

  /**
   * refresh token을 폐기합니다. 토큰이 비어 있거나 저장되어 있지 않은 경우, 이미 폐기되었거나 만료된 경우에도 예외를 던지지 않고 정상적으로 종료합니다.
   *
   * @return 토큰 소유자의 userId. 이미 폐기되었거나 만료된 토큰도 저장되어 있으면 반환하고, 저장되어 있지 않으면 비어 있습니다.
   */
  Optional<UUID> logout(String refreshToken);
}
