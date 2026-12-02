package org.example.eshop.commerce.vector;

import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class GeminiEmbeddingClientTest {
    private static float[] vector(float first, float second) {
        float[] values = new float[VectorSettings.DIMENSIONS];
        values[0] = first;
        values[1] = second;
        return values;
    }

    private static EmbeddingResponse response(float[] values) {
        return new EmbeddingResponse(List.of(new Embedding(values, 0)));
    }

    private static GeminiEmbeddingClient client(boolean enabled, String key, EmbeddingModel model) {
        return new GeminiEmbeddingClient(new VectorSettings(enabled, key, 5, 60, 8), model);
    }

    @Test
    void callsSpringAiWithDocumentAndQueryTasksAndNormalizesOutput() {
        var model = mock(EmbeddingModel.class);
        when(model.call(any(EmbeddingRequest.class))).thenReturn(response(vector(3, 4)));
        var client = client(true, "fixture-key", model);

        float[] document = client.document("Name: Sofa\nDescription: Comfortable seat");
        assertEquals(.6f, document[0], .000001f);
        assertEquals(.8f, document[1], .000001f);
        assertEquals(VectorSettings.DIMENSIONS, client.query("A soft sofa").length);

        var captor = org.mockito.ArgumentCaptor.forClass(EmbeddingRequest.class);
        verify(model, times(2)).call(captor.capture());
        var documentOptions = (GoogleGenAiTextEmbeddingOptions) captor.getAllValues().get(0).getOptions();
        assertEquals(VectorSettings.MODEL, documentOptions.getModel());
        assertEquals(GoogleGenAiTextEmbeddingOptions.TaskType.RETRIEVAL_DOCUMENT, documentOptions.getTaskType());
        assertEquals(VectorSettings.DIMENSIONS, documentOptions.getDimensions());
        assertEquals(true, documentOptions.getAutoTruncate());
        var queryOptions = (GoogleGenAiTextEmbeddingOptions) captor.getAllValues().get(1).getOptions();
        assertEquals(GoogleGenAiTextEmbeddingOptions.TaskType.RETRIEVAL_QUERY, queryOptions.getTaskType());
    }

    @Test
    void rejectsInvalidInputsAndEmbeddingResponses() {
        var model = mock(EmbeddingModel.class);
        var client = client(true, "fixture-key", model);
        assertEquals("VECTOR_INPUT_INVALID", assertThrows(EmbeddingFailure.class,
                () -> client.document(" ")).getMessage());
        assertEquals("VECTOR_INPUT_INVALID", assertThrows(EmbeddingFailure.class,
                () -> client.document("a".repeat(GeminiEmbeddingClient.MAX_TEXT_CHARS + 1))).getMessage());
        verifyNoInteractions(model);

        for (float[] invalid : List.of(vector(0, 0), vector(Float.NaN, 0), vector(Float.POSITIVE_INFINITY, 0),
                new float[VectorSettings.DIMENSIONS - 1], new float[VectorSettings.DIMENSIONS + 1])) {
            var invalidModel = mock(EmbeddingModel.class);
            when(invalidModel.call(any(EmbeddingRequest.class))).thenReturn(response(invalid));
            assertEquals("VECTOR_RESPONSE_INVALID", assertThrows(EmbeddingFailure.class,
                    () -> client(true, "fixture-key", invalidModel).document("Sofa")).getMessage());
        }
    }

    @Test
    void disabledOrUnconfiguredEmbeddingDoesNotCallSpringAi() {
        var model = mock(EmbeddingModel.class);
        assertEquals("VECTOR_NOT_CONFIGURED", assertThrows(EmbeddingFailure.class,
                () -> client(false, "fixture-key", model).query("Sofa")).getMessage());
        assertEquals("VECTOR_NOT_CONFIGURED", assertThrows(EmbeddingFailure.class,
                () -> client(true, "", model).query("Sofa")).getMessage());
        assertEquals("VECTOR_NOT_CONFIGURED", assertThrows(EmbeddingFailure.class,
                () -> client(true, "fixture-key", null).query("Sofa")).getMessage());
        verifyNoInteractions(model);
    }

    @Test
    void providerErrorsAreSanitized() {
        var model = mock(EmbeddingModel.class);
        when(model.call(any(EmbeddingRequest.class))).thenThrow(new IllegalStateException("private provider response"));
        var failure = assertThrows(EmbeddingFailure.class, () -> client(true, "fixture-key", model).query("Sofa"));
        assertEquals("VECTOR_PROVIDER_UNAVAILABLE", failure.getMessage());
        assertFalse(failure.toString().contains("private"));
    }

    @Test
    void boundsConcurrentAndPerMinuteRequests() throws Exception {
        var model = mock(EmbeddingModel.class);
        var arrived = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        var requests = new AtomicInteger();
        when(model.call(any(EmbeddingRequest.class))).thenAnswer(invocation -> {
            requests.incrementAndGet();
            if (arrived.getCount() > 0) {
                arrived.countDown();
                assertTrue(release.await(2, TimeUnit.SECONDS));
            }
            return response(vector(1, 0));
        });
        var client = client(true, "fixture-key", model);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> client.query("Sofa"));
            var second = pool.submit(() -> client.query("Sofa"));
            assertTrue(arrived.await(1, TimeUnit.SECONDS));
            assertEquals("VECTOR_PROVIDER_BUSY", assertThrows(EmbeddingFailure.class,
                    () -> client.query("Sofa")).getMessage());
            release.countDown();
            first.get(2, TimeUnit.SECONDS);
            second.get(2, TimeUnit.SECONDS);
            for (int i = 2; i < 60; i++) client.query("Sofa");
            assertEquals("VECTOR_PROVIDER_BUSY", assertThrows(EmbeddingFailure.class,
                    () -> client.query("Sofa")).getMessage());
            assertEquals(60, requests.get());
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void disabledSearchDoesNotInvokeModelOrDatabase() {
        var jdbc = mock(JdbcTemplate.class);
        var embeddings = mock(GeminiEmbeddingClient.class);
        var disabled = new CatalogVectorSearch(new VectorSettings(false, "fixture-key", 5, 60, 8),
                embeddings, new VectorOutboxRepository(jdbc));
        assertTrue(disabled.searchProducts("Sofa", 5).isEmpty());
        verifyNoInteractions(embeddings, jdbc);
    }
}
