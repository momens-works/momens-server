package works.momens.server.auth;

public record AppleLoginCommand(
    String identityToken, String authorizationCode, String nonce, String name, String device) {}
