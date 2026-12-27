package works.momens.server.auth.internal.jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.internal.config.AuthProperties;
import works.momens.server.auth.internal.refresh.ClientType;
import works.momens.server.auth.internal.refresh.RefreshToken;
import works.momens.server.auth.internal.refresh.RefreshTokenStore;
import works.momens.server.common.api.BusinessException;
import works.momens.server.user.UserService;

class JwtTokenServiceTest {

  private static final String SECRET = "unit-test-momens-auth-jwt-secret-0123456789abcdef";
  private static final Duration ACCESS_TTL = Duration.ofMinutes(15);
  private static final AuthProperties.Google GOOGLE =
      new AuthProperties.Google(
          List.of("test-google-client-id.apps.googleusercontent.com"),
          "https://www.googleapis.com/oauth2/v3/certs");

  private final UserService userService = mock(UserService.class);

  @BeforeEach
  void activeUser() {
    when(userService.preventDeletionIfActive(any())).thenReturn(true);
  }

  private JwtTokenService service(String secret, Clock clock) {
    JwtConfig config = new JwtConfig(properties(secret));
    return new JwtTokenService(
        config.accessTokenEncoder(),
        properties(secret),
        clock,
        new InMemoryRefreshTokenStore(),
        userService);
  }

  @Test
  @DisplayName("발급한 access token은 자체 decoder로 해석되고 subject가 사용자 id다")
  void ownDecoderAcceptsIssuedTokenWithUserIdSubject() {
    JwtConfig config = new JwtConfig(properties(SECRET));
    JwtTokenService service =
        new JwtTokenService(
            config.accessTokenEncoder(),
            properties(SECRET),
            Clock.systemUTC(),
            new InMemoryRefreshTokenStore(),
            userService);
    UUID userId = UUID.randomUUID();

    Jwt decoded = config.accessTokenDecoder().decode(service.issueAccessToken(userId));

    assertThat(decoded.getSubject()).isEqualTo(userId.toString());
    assertThat(decoded.getExpiresAt()).isAfter(decoded.getIssuedAt());
  }

  @Test
  @DisplayName("만료된 access token은 자체 decoder가 거부한다")
  void ownDecoderRejectsExpiredToken() {
    Clock past = Clock.fixed(Instant.now().minus(Duration.ofHours(1)), ZoneOffset.UTC);
    JwtConfig config = new JwtConfig(properties(SECRET));
    JwtTokenService service =
        new JwtTokenService(
            config.accessTokenEncoder(),
            properties(SECRET),
            past,
            new InMemoryRefreshTokenStore(),
            userService);
    String expired = service.issueAccessToken(UUID.randomUUID());

    assertThatThrownBy(() -> config.accessTokenDecoder().decode(expired))
        .isInstanceOf(JwtException.class);
  }

  @Test
  @DisplayName("다른 시크릿의 decoder는 발급한 access token을 거부한다")
  void decoderWithDifferentSecretRejectsToken() {
    JwtTokenService issuer = service(SECRET, Clock.systemUTC());
    JwtConfig attacker =
        new JwtConfig(properties("different-momens-auth-jwt-secret-9876543210zyxwvu"));
    String token = issuer.issueAccessToken(UUID.randomUUID());

    assertThatThrownBy(() -> attacker.accessTokenDecoder().decode(token))
        .isInstanceOf(JwtException.class);
  }

  @Test
  @DisplayName("같은 키로 서명했어도 source OAuth state처럼 audience가 다른 토큰은 자체 decoder가 거부한다")
  void ownDecoderRejectsTokenWithOtherAudience() {
    JwtConfig config = new JwtConfig(properties(SECRET));
    String stateLike = sign(config, List.of("source-oauth"));

    assertThatThrownBy(() -> config.accessTokenDecoder().decode(stateLike))
        .isInstanceOf(JwtException.class);
  }

  @Test
  @DisplayName("audience가 없는 토큰은 자체 decoder가 거부한다")
  void ownDecoderRejectsTokenWithoutAudience() {
    JwtConfig config = new JwtConfig(properties(SECRET));
    String withoutAudience = sign(config, null);

    assertThatThrownBy(() -> config.accessTokenDecoder().decode(withoutAudience))
        .isInstanceOf(JwtException.class);
  }

  @Test
  @DisplayName("refresh는 토큰을 회전하고 옛 토큰을 재사용하면 회전된 토큰까지 거부한다")
  void refreshRotatesTokenAndRejectsReusedRefreshToken() {
    JwtConfig config = new JwtConfig(properties(SECRET));
    InMemoryRefreshTokenStore store = new InMemoryRefreshTokenStore();
    JwtTokenService service =
        new JwtTokenService(
            config.accessTokenEncoder(), properties(SECRET), Clock.systemUTC(), store, userService);
    UUID userId = UUID.randomUUID();
    TokenPair first = service.issueTokenPair(userId, ClientType.MOBILE, "iPhone");

    TokenPair rotated = service.refresh(first.refreshToken());

    assertThat(rotated.accessToken()).isNotBlank();
    assertThat(rotated.refreshToken()).isNotEqualTo(first.refreshToken());
    assertThatThrownBy(() -> service.refresh(first.refreshToken()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(AuthErrorCode.AUTH_REFRESH_TOKEN_INVALID));
    assertThatThrownBy(() -> service.refresh(rotated.refreshToken()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(AuthErrorCode.AUTH_REFRESH_TOKEN_INVALID));
  }

  @Test
  @DisplayName("refresh token을 폐기하면 이미 폐기된 토큰도 소유자를 반환하고 없거나 비어 있으면 빈 값을 반환한다")
  void revokeReturnsOwnerOnlyForStoredRefreshToken() {
    JwtConfig config = new JwtConfig(properties(SECRET));
    InMemoryRefreshTokenStore store = new InMemoryRefreshTokenStore();
    JwtTokenService service =
        new JwtTokenService(
            config.accessTokenEncoder(), properties(SECRET), Clock.systemUTC(), store, userService);
    UUID userId = UUID.randomUUID();
    TokenPair tokenPair = service.issueTokenPair(userId, ClientType.MOBILE, "iPhone");

    assertThat(service.revoke(tokenPair.refreshToken())).contains(userId);

    assertThat(service.revoke(tokenPair.refreshToken())).contains(userId);
    assertThat(service.revoke(null)).isEmpty();
    assertThat(service.revoke("   ")).isEmpty();
    assertThat(service.revoke("missing-refresh-token")).isEmpty();
  }

  @Test
  @DisplayName("device가 길면 코드 포인트 기준 255자로 잘라 저장한다")
  void issueTokenPairTruncatesDeviceToColumnLength() {
    JwtConfig config = new JwtConfig(properties(SECRET));
    InMemoryRefreshTokenStore store = new InMemoryRefreshTokenStore();
    JwtTokenService service =
        new JwtTokenService(
            config.accessTokenEncoder(), properties(SECRET), Clock.systemUTC(), store, userService);
    String longDevice = "😀".repeat(300);

    service.issueTokenPair(UUID.randomUUID(), ClientType.MOBILE, longDevice);

    assertThat(store.tokens.values())
        .singleElement()
        .extracting(RefreshToken::getDevice)
        .satisfies(device -> {
          String storedDevice = (String) device;
          assertThat(storedDevice.codePointCount(0, storedDevice.length())).isEqualTo(255);
          assertThat(storedDevice).endsWith("😀");
        });
  }

  private static String sign(JwtConfig config, List<String> audience) {
    Instant now = Instant.now();
    JwtClaimsSet.Builder claims =
        JwtClaimsSet.builder()
            .subject(UUID.randomUUID().toString())
            .issuedAt(now)
            .expiresAt(now.plus(Duration.ofMinutes(10)));
    if (audience != null) {
      claims.audience(audience);
    }
    return config
        .accessTokenEncoder()
        .encode(
            JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
        .getTokenValue();
  }

  private static AuthProperties properties(String secret) {
    return new AuthProperties(secret, ACCESS_TTL, Duration.ofDays(14), GOOGLE, null);
  }

  private static class InMemoryRefreshTokenStore implements RefreshTokenStore {

    private final Map<String, RefreshToken> tokens = new HashMap<>();

    @Override
    public RefreshToken save(
        UUID userId,
        String tokenHash,
        ClientType clientType,
        String device,
        Instant authenticatedAt,
        Instant expiresAt) {
      RefreshToken refreshToken =
          RefreshToken.builder()
              .userId(userId)
              .tokenHash(tokenHash)
              .clientType(clientType)
              .device(device)
              .authenticatedAt(authenticatedAt)
              .expiresAt(expiresAt)
              .build();
      tokens.put(tokenHash, refreshToken);
      return refreshToken;
    }

    @Override
    public Optional<UUID> findUserIdByTokenHash(String tokenHash) {
      return findByTokenHash(tokenHash).map(RefreshToken::getUserId);
    }

    @Override
    public Optional<RefreshToken> findByTokenHash(String tokenHash) {
      return Optional.ofNullable(tokens.get(tokenHash));
    }

    @Override
    public void revoke(RefreshToken refreshToken, Instant revokedAt) {
      refreshToken.revoke(revokedAt);
    }

    @Override
    public void revokeActiveBySessionScope(
        UUID userId,
        ClientType clientType,
        String device,
        Instant authenticatedAt,
        Instant revokedAt) {
      tokens.values().stream()
          .filter(token -> token.getUserId().equals(userId))
          .filter(token -> token.getClientType() == clientType)
          .filter(token -> Objects.equals(token.getDevice(), device))
          .filter(token -> token.getAuthenticatedAt().equals(authenticatedAt))
          .filter(token -> token.isActive(revokedAt))
          .forEach(token -> token.revoke(revokedAt));
    }

    @Override
    public void revokeAuthenticatedUntil(
        UUID userId, Instant authenticatedUntil, Instant revokedAt) {
      tokens.values().stream()
          .filter(token -> token.getUserId().equals(userId))
          .filter(token -> !token.getAuthenticatedAt().isAfter(authenticatedUntil))
          .forEach(token -> token.revoke(revokedAt));
    }

    @Override
    public void revokeAllByUserId(UUID userId, Instant revokedAt) {
      tokens.values().stream()
          .filter(token -> token.getUserId().equals(userId))
          .forEach(token -> token.revoke(revokedAt));
    }
  }
}
