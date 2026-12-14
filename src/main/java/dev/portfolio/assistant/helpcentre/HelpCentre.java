package dev.portfolio.assistant.helpcentre;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * The help-centre articles in {@code classpath:help-centre/*.md}, split into sections and embedded into a vector
 * store. Indexing runs at startup; if the embedding model is not reachable then, the app still starts, and the
 * first search tries again.
 */
@Component
public class HelpCentre {

    private static final Logger log = LoggerFactory.getLogger(HelpCentre.class);

    private final VectorStore store;

    private final List<HelpSection> sections;

    private final int topK;

    private final double minSimilarity;

    private final String queryInstruction;

    private volatile boolean indexed;

    public HelpCentre(VectorStore store, ResourcePatternResolver resources,
            @Value("${app.help-centre.top-k}") int topK,
            @Value("${app.help-centre.min-similarity}") double minSimilarity,
            @Value("${app.help-centre.query-instruction:}") String queryInstruction) {
        this.store = store;
        this.queryInstruction = queryInstruction;
        this.topK = topK;
        this.minSimilarity = minSimilarity;
        this.sections = load(resources);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void indexAtStartup() {
        try {
            ensureIndexed();
        }
        catch (RuntimeException e) {
            log.warn("Help centre not indexed yet (is the embedding model reachable?): {}", e.getMessage());
        }
    }

    public synchronized void ensureIndexed() {
        if (indexed) {
            return;
        }
        long start = System.nanoTime();
        store.add(sections.stream().map(HelpCentre::toDocument).toList());
        indexed = true;
        log.info("Help centre indexed: {} sections from {} articles in {} ms", sections.size(), articleCount(),
                (System.nanoTime() - start) / 1_000_000);
    }

    /**
     * The sections most similar to the question, best first, above the similarity threshold. Some embedding
     * models (qwen3-embedding among them) expect an instruction before the query but not before the documents.
     */
    public List<HelpMatch> search(String question) {
        ensureIndexed();
        List<Document> documents = store.similaritySearch(SearchRequest.builder()
            .query(queryInstruction + question)
            .topK(topK)
            .similarityThreshold(minSimilarity)
            .build());
        return documents.stream()
            .map(d -> new HelpMatch(d.getId(), meta(d, "slug"), meta(d, "article"), meta(d, "section"),
                    meta(d, "body"), Objects.requireNonNullElse(d.getScore(), 0.0)))
            .sorted(Comparator.comparingDouble(HelpMatch::score).reversed())
            .toList();
    }

    public List<HelpSection> sections() {
        return sections;
    }

    public long articleCount() {
        return sections.stream().map(HelpSection::slug).distinct().count();
    }

    public boolean isIndexed() {
        return indexed;
    }

    private static Document toDocument(HelpSection section) {
        return Document.builder()
            .id(section.id())
            .text(section.embeddingText())
            .metadata("slug", section.slug())
            .metadata("article", section.article())
            .metadata("section", section.section())
            .metadata("body", section.body())
            .build();
    }

    private static String meta(Document document, String key) {
        return String.valueOf(document.getMetadata().get(key));
    }

    private static List<HelpSection> load(ResourcePatternResolver resolver) {
        try {
            Resource[] articles = resolver.getResources("classpath:help-centre/*.md");
            Arrays.sort(articles, Comparator.comparing(Resource::getFilename));
            List<HelpSection> all = new ArrayList<>();
            for (Resource article : articles) {
                String slug = Objects.requireNonNull(article.getFilename()).replaceFirst("\\.md$", "");
                all.addAll(HelpArticleParser.parse(slug, article.getContentAsString(StandardCharsets.UTF_8)));
            }
            if (all.isEmpty()) {
                throw new IllegalStateException("No help-centre articles found in classpath:help-centre/");
            }
            return List.copyOf(all);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
