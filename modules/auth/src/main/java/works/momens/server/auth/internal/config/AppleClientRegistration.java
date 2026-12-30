package works.momens.server.auth.internal.config;

/** Apple 인증에 필요한 클라이언트 정보입니다. Redirect URI는 웹 인증에 필요하며, iOS 앱의 인증에서는 사용하지 않습니다. */
public record AppleClientRegistration(String clientId, String redirectUri) {}
