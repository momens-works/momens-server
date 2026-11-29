package works.momens.server.minsu.digest;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("momens.minsu.signal-digest")
record MinsuSignalDigestProperties(@DefaultValue("false") boolean enabled) {}
