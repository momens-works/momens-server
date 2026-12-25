package works.momens.server.auth.internal.apple;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import works.momens.server.auth.internal.config.AppleProperties;

@Configuration
@EnableConfigurationProperties(AppleProperties.class)
class AppleOAuthConfig {}
