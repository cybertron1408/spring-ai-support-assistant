package dev.portfolio.assistant.assistant;

import java.util.List;

/**
 * The answer to one customer message.
 *
 * @param sources the help-centre sections the model was shown for this message
 * @param actions what the tools actually did, as recorded by the server (not as described by the model)
 * @param checks corrections made to the answer because it did not match what the tools did
 * @param redacted kinds of sensitive data removed from the message before the model saw it
 */
public record ChatReply(String sessionId, String answer, List<Source> sources, List<AssistantAction> actions,
        List<String> checks, List<String> redacted, String model, TokenUsage usage, long durationMs) {

    public record Source(String article, String section, String slug, double score) {
    }

    public record TokenUsage(Integer promptTokens, Integer completionTokens, Integer totalTokens) {
    }
}
