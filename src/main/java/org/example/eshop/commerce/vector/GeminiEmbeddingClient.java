package org.example.eshop.commerce.vector;

import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Component
public class GeminiEmbeddingClient {
    static final int MAX_TEXT_CHARS = 12000;
    private final VectorSettings settings;
    private final EmbeddingModel model;
    private final Semaphore inFlight = new Semaphore(2);
    private final ArrayDeque<Long> requestTimes = new ArrayDeque<>();

    @Autowired
    public GeminiEmbeddingClient(VectorSettings settings, ObjectProvider<EmbeddingModel> models) {
        this(settings, models.getIfAvailable());
    }

    GeminiEmbeddingClient(VectorSettings settings, EmbeddingModel model) {
        this.settings = settings;
        this.model = model;
    }

    public float[] document(String text) {
        return embed(text, GoogleGenAiTextEmbeddingOptions.TaskType.RETRIEVAL_DOCUMENT);
    }

    public float[] query(String text) {
        return embed(text, GoogleGenAiTextEmbeddingOptions.TaskType.RETRIEVAL_QUERY);
    }

    private float[] embed(String text, GoogleGenAiTextEmbeddingOptions.TaskType taskType) {
        if (!settings.enabled() || !settings.configured() || model == null) {
            throw new EmbeddingFailure("VECTOR_NOT_CONFIGURED");
        }
        if (text == null || text.isBlank() || text.length() > MAX_TEXT_CHARS) {
            throw new EmbeddingFailure("VECTOR_INPUT_INVALID");
        }
        if (!inFlight.tryAcquire()) {
            throw new EmbeddingFailure("VECTOR_PROVIDER_BUSY");
        }
        try {
            synchronized (requestTimes) {
                long now = System.nanoTime();
                while (!requestTimes.isEmpty() && now - requestTimes.peekFirst() >= TimeUnit.MINUTES.toNanos(1)) {
                    requestTimes.removeFirst();
                }
                if (requestTimes.size() >= 60) {
                    throw new EmbeddingFailure("VECTOR_PROVIDER_BUSY");
                }
                requestTimes.addLast(now);
            }

            var options = GoogleGenAiTextEmbeddingOptions.builder()
                    .model(VectorSettings.MODEL)
                    .taskType(taskType)
                    .dimensions(VectorSettings.DIMENSIONS)
                    .autoTruncate(true)
                    .build();
            EmbeddingResponse response = model.call(new EmbeddingRequest(List.of(text), options));
            if (response == null || response.getResults() == null || response.getResults().size() != 1) {
                throw new EmbeddingFailure("VECTOR_RESPONSE_INVALID");
            }
            Embedding result = response.getResult();
            return normalize(result == null ? null : result.getOutput());
        } catch (EmbeddingFailure expected) {
            throw expected;
        } catch (RuntimeException unavailable) {
            throw new EmbeddingFailure("VECTOR_PROVIDER_UNAVAILABLE");
        } finally {
            inFlight.release();
        }
    }

    private static float[] normalize(float[] values) {
        if (values == null || values.length != VectorSettings.DIMENSIONS) {
            throw new EmbeddingFailure("VECTOR_RESPONSE_INVALID");
        }
        double norm = 0;
        for (float value : values) {
            if (!Float.isFinite(value)) {
                throw new EmbeddingFailure("VECTOR_RESPONSE_INVALID");
            }
            norm = Math.hypot(norm, value);
        }
        if (!Double.isFinite(norm) || norm == 0) {
            throw new EmbeddingFailure("VECTOR_RESPONSE_INVALID");
        }
        float[] normalized = new float[values.length];
        for (int i = 0; i < values.length; i++) {
            normalized[i] = (float) (values[i] / norm);
        }
        return normalized;
    }

    static String vectorText(float[] values) {
        if (values.length != VectorSettings.DIMENSIONS) throw new EmbeddingFailure("VECTOR_RESPONSE_INVALID");
        StringBuilder result = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) {
            if (!Float.isFinite(values[i])) throw new EmbeddingFailure("VECTOR_RESPONSE_INVALID");
            if (i > 0) result.append(',');
            result.append(Float.toString(values[i]));
        }
        return result.append(']').toString();
    }
}
