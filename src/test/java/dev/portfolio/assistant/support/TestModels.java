package dev.portfolio.assistant.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** The test doubles for the models, and a fixed clock so dates in answers and refund windows are stable. */
public final class TestModels {

    /** 14 Dec 2026, 12:00 IST. */
    public static final Instant NOW = Instant.parse("2026-12-14T06:30:00Z");

    private TestModels() {
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Embeddings {

        @Bean
        WordHashEmbeddingModel wordHashEmbeddingModel() {
            return new WordHashEmbeddingModel();
        }

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Chat {

        @Bean
        ScriptedChatModel scriptedChatModel() {
            return new ScriptedChatModel();
        }
    }
}
