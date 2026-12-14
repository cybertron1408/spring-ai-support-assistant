package dev.portfolio.assistant.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * The prompt files in {@code classpath:prompts/}. Placeholders like {@code {today}} are filled in by plain
 * replacement, so customer text and JSON braces never go through a template engine.
 */
@Component
public class PromptFiles {

    private final ResourceLoader resources;

    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public PromptFiles(ResourceLoader resources) {
        this.resources = resources;
    }

    public String render(String name, Map<String, String> values) {
        String text = cache.computeIfAbsent(name, this::load);
        for (Map.Entry<String, String> value : values.entrySet()) {
            text = text.replace("{" + value.getKey() + "}", value.getValue());
        }
        return text;
    }

    private String load(String name) {
        try (var in = resources.getResource("classpath:prompts/" + name).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        catch (IOException e) {
            throw new UncheckedIOException("Cannot read prompt " + name, e);
        }
    }
}
