package works.momens.server.minsu.urgency;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;
import works.momens.server.minsu.llm.LlmExecutionProperties;

@Validated
@ConfigurationProperties("momens.minsu.signal-urgency")
record MinsuSignalUrgencyProperties(
    @DefaultValue("false") boolean enabled,
    @DefaultValue @NestedConfigurationProperty LlmExecutionProperties execution) {}
