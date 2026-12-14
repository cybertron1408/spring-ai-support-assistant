package dev.portfolio.assistant.config;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Which models are configured, for the API's info endpoint and the replies. */
@Component
public class ModelInfo {

    private final Environment env;

    public ModelInfo(Environment env) {
        this.env = env;
    }

    public String chatProvider() {
        return env.getProperty("spring.ai.model.chat", "ollama");
    }

    public String chatModel() {
        return switch (chatProvider()) {
            case "anthropic" -> env.getProperty("spring.ai.anthropic.chat.model", "claude");
            case "ollama" -> env.getProperty("spring.ai.ollama.chat.model", "unknown");
            default -> chatProvider();
        };
    }

    public String embeddingModel() {
        return "ollama".equals(env.getProperty("spring.ai.model.embedding", "ollama"))
                ? env.getProperty("spring.ai.ollama.embedding.model", "unknown")
                : env.getProperty("spring.ai.model.embedding");
    }
}
