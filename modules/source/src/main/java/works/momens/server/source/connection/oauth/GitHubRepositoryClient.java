package works.momens.server.source.connection.oauth;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import works.momens.server.common.api.BusinessException;
import works.momens.server.source.SourceErrorCode;

/** 공개 저장소를 읽을 수 있다는 사실만으로 webhook을 이 연결에 귀속시킬 수 없습니다. */
@RequiredArgsConstructor
class GitHubRepositoryClient {
  private final RestClient client;

  void requireAdmin(String token, String repository) {
    String[] parts = repository.split("/", -1);
    try {
      var response =
          client
              .get()
              .uri("/repos/{owner}/{name}", parts[0], parts[1])
              .headers(headers -> headers.setBearerAuth(token))
              .retrieve()
              .toEntity(new ParameterizedTypeReference<Map<String, Object>>() {});
      var body = response.getBody();
      if (response.getStatusCode() != HttpStatus.OK
          || body == null
          || !(body.get("full_name") instanceof String name)
          || !repository.equalsIgnoreCase(name)
          || !(body.get("permissions") instanceof Map<?, ?> permissions)
          || !Boolean.TRUE.equals(permissions.get("admin"))) {
        throw new BusinessException(SourceErrorCode.SOURCE_GITHUB_ADMIN_REQUIRED);
      }
    } catch (RestClientResponseException ex) {
      throw new BusinessException(
          switch (ex.getStatusCode().value()) {
            case 401 -> SourceErrorCode.SOURCE_REAUTH_REQUIRED;
            case 403, 404 -> SourceErrorCode.SOURCE_GITHUB_ADMIN_REQUIRED;
            default -> SourceErrorCode.SOURCE_GITHUB_VERIFICATION_FAILED;
          });
    } catch (RestClientException ex) {
      throw new BusinessException(SourceErrorCode.SOURCE_GITHUB_VERIFICATION_FAILED);
    }
  }
}
