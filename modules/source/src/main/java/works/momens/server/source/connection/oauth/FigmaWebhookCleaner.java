package works.momens.server.source.connection.oauth;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClientException;
import works.momens.server.source.connection.SourceCredentialRepository;

/** 비활성화·재설정·실패 보상·워크스페이스 삭제에서 지정한 webhook만 best effort로 정리합니다. */
@Component
@RequiredArgsConstructor
@Slf4j
public class FigmaWebhookCleaner {

  private final SourceCredentialRepository credentialRepository;
  private final TokenEncryptor tokenEncryptor;
  private final FigmaWebhookClient client;

  public void delete(UUID connectionId, String webhookId) {
    String token = findToken(connectionId, webhookId);
    if (token != null) {
      deleteWithToken(connectionId, webhookId, token);
    }
  }

  /**
   * 연결과 token이 같은 트랜잭션에서 지워질 때 사용합니다. token을 먼저 읽고 commit한 뒤에 HTTP를 호출합니다.
   *
   * <p>{@code afterCommit}이 끝나야 DB 커넥션이 반환되므로 HTTP는 별도 스레드에서 호출합니다. 호출 중에 서버가 종료되면 webhook이 남을 수
   * 있습니다.
   */
  public void deleteAfterCommit(UUID connectionId, String webhookId) {
    String token = findToken(connectionId, webhookId);
    if (token == null) {
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            Thread.startVirtualThread(() -> deleteWithToken(connectionId, webhookId, token));
          }
        });
  }

  private String findToken(UUID connectionId, String webhookId) {
    try {
      var credential = credentialRepository.findById(connectionId);
      String token =
          credential.isPresent()
              ? tokenEncryptor.decrypt(credential.get().getAccessTokenEnc())
              : "";
      if (token.isBlank()) {
        log.warn(
            "Figma webhook cleanup skipped connectionId={} webhookId={} reason=missing_token",
            connectionId,
            webhookId);
        return null;
      }
      return token;
    } catch (DataAccessException
        | TransactionException
        | IllegalArgumentException
        | IllegalStateException e) {
      log.warn(
          "Figma webhook cleanup failed connectionId={} webhookId={} failureType={}",
          connectionId,
          webhookId,
          e.getClass().getSimpleName());
      return null;
    }
  }

  void deleteWithToken(UUID connectionId, String webhookId, String token) {
    try {
      int status = client.delete(token, webhookId);
      if (status < 200 || status >= 300) {
        log.warn(
            "Figma webhook cleanup failed connectionId={} webhookId={} status={}",
            connectionId,
            webhookId,
            status);
      }
    } catch (IllegalArgumentException | IllegalStateException | RestClientException e) {
      log.warn(
          "Figma webhook cleanup failed connectionId={} webhookId={} failureType={}",
          connectionId,
          webhookId,
          e.getClass().getSimpleName());
    }
  }
}
