package org.example.eshop.commerce.vector;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.List;

@Service
public class CatalogVectorSearch {
    private final VectorSettings settings;
    private final GeminiEmbeddingClient embeddings;
    private final VectorOutboxRepository vectors;
    public CatalogVectorSearch(VectorSettings settings, GeminiEmbeddingClient embeddings, VectorOutboxRepository vectors) {
        this.settings = settings; this.embeddings = embeddings; this.vectors = vectors;
    }

    /** An empty result is the caller's signal to use its existing SQL catalog fallback. */
    public List<Long> searchProducts(String question, int limit) {
        if (!settings.enabled() || !settings.configured() || question == null || question.isBlank() || limit < 1 ||
                question.length() > 1000 || TransactionSynchronizationManager.isActualTransactionActive()) return List.of();
        int boundedLimit = Math.min(20, limit);
        try {
            String vector = GeminiEmbeddingClient.vectorText(embeddings.query(question));
            return vectors.findNearestActiveProducts(VectorSettings.MODEL, vector, boundedLimit);
        } catch (RuntimeException unavailable) {
            return List.of();
        }
    }
}
