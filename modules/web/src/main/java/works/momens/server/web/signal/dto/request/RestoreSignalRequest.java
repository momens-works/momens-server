package works.momens.server.web.signal.dto.request;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record RestoreSignalRequest(@NotNull UUID actionId) {}
