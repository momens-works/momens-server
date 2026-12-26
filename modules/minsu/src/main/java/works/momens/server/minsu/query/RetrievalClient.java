package works.momens.server.minsu.query;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import works.momens.server.common.api.BusinessException;
import works.momens.server.minsu.MinsuErrorCode;
import works.momens.server.minsu.llm.MinsuJson;

@Component
@EnableConfigurationProperties(MinsuQueryProperties.class)
class RetrievalClient {
  private static final List<String> ALLOWED = List.of("VISIBILITY_PUBLIC", "VISIBILITY_WORKSPACE");
  private final MinsuQueryProperties properties;
  private final MinsuJson json;
  private final HttpClient client;

  RetrievalClient(MinsuQueryProperties properties, MinsuJson json) {
    this.properties = properties;
    this.json = json;
    client = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
  }

  @PreDestroy
  void close() {
    client.close();
  }

  List<Hit> search(UUID workspaceId, UUID userId, String query, int topK) {
    if (properties.retrievalUrl() == null) {
      throw new BusinessException(MinsuErrorCode.MINSU_SEARCH_UNAVAILABLE);
    }
    var request =
        new Request(
            workspaceId, userId, query, topK, new PermissionContext(workspaceId, userId, ALLOWED));
    HttpRequest httpRequest =
        HttpRequest.newBuilder(properties.retrievalUrl().resolve("/internal/v1/search"))
            .timeout(properties.timeout())
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.write(request)))
            .build();
    HttpResponse<String> response;
    try {
      response = client.send(httpRequest, HttpResponse.BodyHandlers.ofString());
    } catch (HttpTimeoutException ex) {
      throw new BusinessException(MinsuErrorCode.MINSU_SEARCH_TIMEOUT);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new BusinessException(MinsuErrorCode.MINSU_SEARCH_UNAVAILABLE);
    } catch (IOException ex) {
      throw new BusinessException(MinsuErrorCode.MINSU_SEARCH_UNAVAILABLE);
    }
    if (response.statusCode() == 409 || response.statusCode() >= 500) {
      throw new BusinessException(MinsuErrorCode.MINSU_SEARCH_UNAVAILABLE);
    }
    if (response.statusCode() != 200) {
      throw invalidResponse();
    }
    Response result =
        json.read(response.body(), Response.class)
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
      List<Snippet> evidence) {}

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
