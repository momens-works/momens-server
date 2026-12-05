package works.momens.server.minsu.llm;

public record ModelSelection(
    LlmUseCase useCase, String provider, String model, String project, String location) {}
