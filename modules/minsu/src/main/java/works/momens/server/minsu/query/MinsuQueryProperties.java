package works.momens.server.minsu.query;

import jakarta.validation.constraints.AssertTrue;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("momens.minsu.query")
record MinsuQueryProperties(
    URI retrievalUrl, @DefaultValue("3s") Duration timeout, boolean answerEnabled) {
  @AssertTrue
  public boolean isValid() {
    return timeout.isPositive()
        && (retrievalUrl == null
            || (retrievalUrl.getHost() != null
                && retrievalUrl.getUserInfo() == null
                && retrievalUrl.getQuery() == null
                && retrievalUrl.getFragment() == null
                && (retrievalUrl.getPath().isEmpty() || "/".equals(retrievalUrl.getPath()))
                && ("http".equals(retrievalUrl.getScheme())
                    || "https".equals(retrievalUrl.getScheme()))));
  }
}
