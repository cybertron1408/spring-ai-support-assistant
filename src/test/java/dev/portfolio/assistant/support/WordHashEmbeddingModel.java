package dev.portfolio.assistant.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * A deterministic stand-in for an embedding model: words are hashed into a vector, so texts that share words
 * are similar. Good enough to test retrieval wiring without a model server.
 */
public class WordHashEmbeddingModel implements EmbeddingModel {

    private static final int DIMENSIONS = 512;

    private static final Set<String> STOP_WORDS = Set.of("the", "and", "for", "you", "your", "are", "can", "how",
            "with", "this", "that", "was", "our", "not", "what", "does", "will", "from", "have");

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> embeddings = new ArrayList<>();
        List<String> texts = request.getInstructions();
        for (int i = 0; i < texts.size(); i++) {
            embeddings.add(new Embedding(vector(texts.get(i)), i));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        return vector(document.getText());
    }

    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    static float[] vector(String text) {
        float[] v = new float[DIMENSIONS];
        for (String word : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (word.length() > 2 && !STOP_WORDS.contains(word)) {
                v[Math.floorMod(stem(word).hashCode(), DIMENSIONS)] += 1;
            }
        }
        if (allZero(v)) {
            v[0] = 1;
        }
        double norm = 0;
        for (float x : v) {
            norm += x * x;
        }
        if (norm > 0) {
            for (int i = 0; i < v.length; i++) {
                v[i] /= (float) Math.sqrt(norm);
            }
        }
        return v;
    }

    private static boolean allZero(float[] v) {
        for (float x : v) {
            if (x != 0) {
                return false;
            }
        }
        return true;
    }

    private static String stem(String word) {
        return word.endsWith("s") && word.length() > 4 ? word.substring(0, word.length() - 1) : word;
    }
}
