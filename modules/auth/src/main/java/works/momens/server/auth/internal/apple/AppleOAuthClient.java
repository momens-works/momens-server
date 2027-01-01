package works.momens.server.auth.internal.apple;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ssl.pem.PemContent;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import works.momens.server.auth.AuthErrorCode;
import works.momens.server.auth.internal.config.AppleClientRegistration;
import works.momens.server.auth.internal.config.AppleProperties;
import works.momens.server.common.api.BusinessException;

@Slf4j
public class AppleOAuthClient {

  private static final String AUTHORIZATION_URI = "https://appleid.apple.com/auth/authorize";
  private static final String CLIENT_SECRET_AUDIENCE = "https://appleid.apple.com";
  private static final Duration CLIENT_SECRET_TTL = Duration.ofMinutes(5);

  private final RestClient restClient;
  private final AppleProperties properties;
  private final JWSSigner clientSecretSigner;

  AppleOAuthClient(RestClient restClient, AppleProperties properties) {
    this.restClient = restClient;
    this.properties = properties;
    this.clientSecretSigner =
        properties.isConfigured() ? clientSecretSigner(properties.privateKey()) : null;
  }

  /** Apple 인증 규격에 따라 이름이나 이메일을 요청하는 경우에는 인증 결과를 {@code form_post} 방식으로 전달받아야 합니다. */
  public String authorizationUrl(AppleClientRegistration client, String state, String nonce) {
    return UriComponentsBuilder.fromUriString(AUTHORIZATION_URI)
        .queryParam("client_id", client.clientId())
        .queryParam("redirect_uri", client.redirectUri())
        .queryParam("response_type", "code")
        .queryParam("response_mode", "form_post")
        .queryParam("scope", "name email")
        .queryParam("state", state)
        .queryParam("nonce", AppleTokenVerifier.sha256Hex(nonce))
        .build()
        .encode()
        .toUriString();
  }

  public AppleTokens exchangeCode(AppleClientRegistration client, String code) {
    if (clientSecretSigner == null) {
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_UNCONFIGURED);
    }
    TokenResponse response = requestToken(client, code);
    if (!StringUtils.hasText(response.refreshToken()) || !StringUtils.hasText(response.idToken())) {
      log.warn("apple code exchange failed: error={}", response.error());
      if ("invalid_grant".equals(response.error())) {
        throw new BusinessException(AuthErrorCode.AUTH_APPLE_TOKEN_INVALID);
      }
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_EXCHANGE_FAILED);
    }
    return new AppleTokens(response.refreshToken(), response.idToken());
  }

  /** 이미 폐기된 토큰에도 Apple은 성공으로 응답합니다. 폐기하지 못하면 예외를 발생시킵니다. */
  public void revoke(String clientId, String refreshToken) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("client_id", clientId);
    form.add("client_secret", clientSecret(clientId));
    form.add("token", refreshToken);
    form.add("token_type_hint", "refresh_token");
    restClient
        .post()
        .uri(properties.revokeUri())
        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .body(form)
        .retrieve()
        .toBodilessEntity();
  }

  private TokenResponse requestToken(AppleClientRegistration client, String code) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "authorization_code");
    form.add("client_id", client.clientId());
    form.add("client_secret", clientSecret(client.clientId()));
    form.add("code", code);
    if (client.redirectUri() != null) {
      form.add("redirect_uri", client.redirectUri());
    }
    try {
      return restClient
          .post()
          .uri(properties.tokenUri())
          .contentType(MediaType.APPLICATION_FORM_URLENCODED)
          .body(form)
          .retrieve()
          // Apple은 HTTP 400 응답 본문의 error 값을 통해 구체적인 오류 원인을 전달하므로, 4xx 응답도 본문을 확인한 뒤 오류를 처리합니다.
          .onStatus(HttpStatusCode::is4xxClientError, (request, response) -> {})
          .requiredBody(TokenResponse.class);
    } catch (RestClientException | IllegalStateException e) {
      log.warn("apple code exchange failed: exception={}", e.getClass().getSimpleName());
      throw new BusinessException(AuthErrorCode.AUTH_APPLE_EXCHANGE_FAILED);
    }
  }

  private String clientSecret(String clientId) {
    Instant now = Instant.now();
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(properties.keyId()).build(),
            new JWTClaimsSet.Builder()
                .issuer(properties.teamId())
                .subject(clientId)
                .audience(CLIENT_SECRET_AUDIENCE)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(CLIENT_SECRET_TTL)))
                .build());
    try {
      jwt.sign(clientSecretSigner);
    } catch (JOSEException e) {
      throw new IllegalStateException("Failed to sign Apple client secret", e);
    }
    return jwt.serialize();
  }

  private static JWSSigner clientSecretSigner(String privateKeyPem) {
    try {
      return new ECDSASigner(PemContent.of(privateKeyPem).getPrivateKey(), Curve.P_256);
    } catch (JOSEException e) {
      throw new IllegalStateException("Apple private key is not usable for ES256", e);
    }
  }

  private record TokenResponse(
      @JsonProperty("refresh_token") String refreshToken,
      @JsonProperty("id_token") String idToken,
      String error) {}
}
