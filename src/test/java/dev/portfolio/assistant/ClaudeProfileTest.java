package dev.portfolio.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import dev.portfolio.assistant.config.ModelInfo;
import dev.portfolio.assistant.support.TestModels;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** The claude profile swaps the chat model for Claude without code changes. No call is made to the API. */
@SpringBootTest(properties = "spring.ai.anthropic.api-key=test-key-never-sent")
@ActiveProfiles({ "test", "claude" })
@Import(TestModels.Embeddings.class)
class ClaudeProfileTest {

    @Autowired
    private ChatModel chatModel;

    @Autowired
    private ModelInfo modelInfo;

    @Test
    void usesClaudeForChat() {
        assertThat(chatModel).isInstanceOf(AnthropicChatModel.class);
        assertThat(modelInfo.chatProvider()).isEqualTo("anthropic");
        assertThat(modelInfo.chatModel()).isEqualTo("claude-opus-5-5");
    }
}
