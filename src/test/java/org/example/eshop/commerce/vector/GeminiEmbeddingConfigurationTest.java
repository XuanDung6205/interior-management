package org.example.eshop.commerce.vector;

import com.google.genai.Client;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.junit.jupiter.api.Assertions.*;

class GeminiEmbeddingConfigurationTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(GeminiEmbeddingConfiguration.class)
            .withPropertyValues("GEMINI_API_KEY=");

    @Test
    void doesNotCreateProviderModelWhenDisabledOrMissingKey() {
        contextRunner.withPropertyValues(
                "commerce.vector.enabled=false",
                "spring.ai.google.genai.embedding.api-key=fixture-key")
                .run(context -> assertFalse(context.containsBean("googleGenAiEmbeddingModel")));

        contextRunner.withPropertyValues(
                "commerce.vector.enabled=true",
                "spring.ai.google.genai.embedding.api-key=")
                .run(context -> assertFalse(context.containsBean("googleGenAiEmbeddingModel")));
    }

    @Test
    void createsSpringAiEmbeddingModelWhenEnabledAndConfigured() {
        contextRunner.withPropertyValues(
                "commerce.vector.enabled=true",
                "spring.ai.google.genai.embedding.api-key=fixture-key")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertTrue(context.getBean(EmbeddingModel.class) instanceof
                            org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel);
                    assertNotNull(context.getBean(Client.class));
                });
    }

    @Test
    void boundsProviderTransportAndLeavesRetriesToTheOutbox() {
        var httpOptions = GeminiEmbeddingConfiguration.googleGenAiHttpOptions();
        assertEquals("https://generativelanguage.googleapis.com/", httpOptions.baseUrl().orElseThrow());
        assertEquals(12_000, httpOptions.timeout().orElseThrow());
        assertEquals(1, httpOptions.retryOptions().orElseThrow().attempts().orElseThrow());

        assertFalse(GeminiEmbeddingConfiguration.googleGenAiHttpClient().followRedirects());
        assertFalse(GeminiEmbeddingConfiguration.googleGenAiHttpClient().followSslRedirects());
    }
}
