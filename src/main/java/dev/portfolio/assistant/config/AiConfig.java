package dev.portfolio.assistant.config;

import dev.portfolio.assistant.assistant.HelpCentreAdvisor;
import dev.portfolio.assistant.assistant.SupportTools;
import dev.portfolio.assistant.helpcentre.HelpCentre;
import java.time.Clock;
import java.util.List;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.ai.session.compaction.TurnCountTrigger;
import org.springframework.ai.session.compaction.WindowCompactionStrategy;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AiConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * The help centre is eight short articles, so an in-memory store is enough. For a real help centre this bean
     * becomes PgVectorStore (the app already runs on PostgreSQL) and nothing else changes.
     */
    @Bean
    VectorStore helpCentreStore(EmbeddingModel embeddingModel) {
        return SimpleVectorStore.builder(embeddingModel).build();
    }

    /**
     * The customer-facing assistant: the three tools, the conversation history (kept in the database, trimmed to
     * the last turns so the prompt stays small) and the help-centre retrieval.
     */
    @Bean
    ChatClient supportChatClient(ChatClient.Builder builder, SessionService sessions, SupportTools tools,
            HelpCentre helpCentre, @Value("${app.assistant.max-turns-kept}") int maxTurns) {
        List<Advisor> session = SessionAdvisors.builder(sessions)
            .compaction(new TurnCountTrigger(maxTurns), WindowCompactionStrategy.builder().lastTurns(maxTurns).build())
            .build();
        return builder.clone()
            .defaultTools(tools)
            .defaultAdvisors(session)
            .defaultAdvisors(new HelpCentreAdvisor(helpCentre))
            .build();
    }

    /** Email triage: one call, structured output, no tools and no memory. */
    @Bean
    ChatClient triageChatClient(ChatClient.Builder builder) {
        return builder.clone().build();
    }
}
