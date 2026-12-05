package works.momens.server.minsu.digest;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(MinsuSignalDigestProperties.class)
class SignalDigestConfiguration {}
