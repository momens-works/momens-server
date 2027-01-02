package works.momens.server.minsu.urgency;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(MinsuSignalUrgencyProperties.class)
class SignalUrgencyConfiguration {}
