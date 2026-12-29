package works.momens.server.minsu.query;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.annotation.PreDestroy;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import works.momens.server.common.api.BusinessException;
import works.momens.server.minsu.MinsuErrorCode;
import works.momens.server.minsu.llm.MinsuJson;

@Component
@EnableConfigurationProperties(MinsuQueryProperties.class)
class RetrievalClient {
  private static final List<String> ALLOWED = List.of("VISIBILITY_PUBLIC", "VISIBILITY_WORKSPACE");
  private final MinsuQueryProperties properties;
  private final MinsuJson json;
  private final HttpClient http;
  private final RestClient client;

  RetrievalClient(MinsuQueryProperties properties, MinsuJson json, RestClient.Builder builder) {
    this.properties = properties;
    this.json = json;
    http = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
    var factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(properties.timeout());
    client = builder.requestFactory(factory).build();
  }

  @PreDestroy
  void close() {
    http.close();
  }

  List<Hit> search(UUID workspaceId, UUID userId, String query, int topK) {
    if (properties.retrievalUrl() == null) {
      throw new BusinessException(MinsuErrorCode.MINSU_SEARCH_UNAVAILABLE);
    }
    var request =
        new Request(
            workspaceId, userId, query, topK, new PermissionContext(workspaceId, userId, ALLOWED));
    String body;
    long started = System.nanoTime();
    try {
      body =
          client
              .post()
              .uri(properties.retrievalUrl().resolve("/internal/v1/search?includeEvidenceIds=true"))
              .contentType(MediaType.APPLICATION_JSON)
              .body(json.write(request))
              .exchange((ignored, response) -> {
                int status = response.getStatusCode().value();
                if (status == 409 || status >= 500) {
                  throw new BusinessException(MinsuErrorCode.MINSU_SEARCH_UNAVAILABLE);
                }
                if (status != 200) throw invalidResponse();
                return new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
              });
    } catch (ResourceAccessException ex) {
      if (ex.contains(InterruptedException.class)) {
        Thread.currentThread().interrupt();
        throw new BusinessException(MinsuErrorCode.MINSU_SEARCH_UNAVAILABLE);
      }
      // JDK 요청 팩토리는 본문 수신 중 기한이 지나면 스트림을 닫아 일반 I/O 오류를 반환합니다.
      if (ex.contains(HttpTimeoutException.class)
          || Duration.ofNanos(System.nanoTime() - started).compareTo(properties.timeout()) >= 0) {
        throw new BusinessException(MinsuErrorCode.MINSU_SEARCH_TIMEOUT);
      }
      throw new BusinessException(MinsuErrorCode.MINSU_SEARCH_UNAVAILABLE);
    }
    Response result =
        json.read(body, Response.class)
            .filter(value -> workspaceId.equals(value.workspaceId()) && query.equals(value.query()))
            .orElseThrow(RetrievalClient::invalidResponse);
    List<Hit> hits = result.results() == null ? List.of() : result.results();
    if (hits.size() > topK
        || hits.stream()
            .anyMatch(hit ->
                hit == null
                    || hit.documentId() == null
                    || hit.resultType() == null
                    || !Double.isFinite(hit.score())
                    || hit.evidence() != null
                        && hit.evidence().stream()
                            .anyMatch(e -> e == null || e.sourceRefId() == null))) {
      throw invalidResponse();
    }
    return hits;
  }

  private static BusinessException invalidResponse() {
    return new BusinessException(MinsuErrorCode.MINSU_SEARCH_INVALID_RESPONSE);
  }

  private record Request(
      UUID workspaceId, UUID userId, String query, int topK, PermissionContext permissionContext) {}

  private record PermissionContext(UUID workspaceId, UUID userId, List<String> allowedVisibility) {}

  @JsonIgnoreProperties(ignoreUnknown = true)
  private record Response(UUID workspaceId, String query, List<Hit> results) {}

  @JsonIgnoreProperties(ignoreUnknown = true)
  record Hit(
      UUID memoryId,
      UUID taskId,
      UUID documentId,
      String resultType,
      String title,
      String summary,
      double score,
      String memoryType,
      String sourceType,
      Set<UUID> evidenceIds,
      List<Snippet> evidence) {

    boolean hasSharedEvidence() {
      return evidenceIds != null
          && evidenceIds.stream().noneMatch(Objects::isNull)
          && evidence != null
          && !evidence.isEmpty()
          && evidence.stream().allMatch(e -> e.isShared() && evidenceIds.contains(e.sourceRefId()));
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record Snippet(
      UUID sourceRefId,
      String sourceType,
      String sourceUrl,
      String title,
      String snippet,
      String authorName,
      String sourceCreatedAt,
      String visibility) {
    boolean isShared() {
      return visibility != null && ALLOWED.contains(visibility);
    }
  }
}
