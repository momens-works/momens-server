package works.momens.server.minsu.digest;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;
import org.springframework.boot.context.properties.bind.DefaultValue;
import works.momens.server.minsu.llm.LlmExecutionProperties;

@ConfigurationProperties("momens.minsu.signal-digest")
record MinsuSignalDigestProperties(
    @DefaultValue("false") boolean enabled,
    @DefaultValue @NestedConfigurationProperty LlmExecutionProperties execution) {}
