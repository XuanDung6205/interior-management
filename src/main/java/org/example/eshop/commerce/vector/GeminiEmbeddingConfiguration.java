package org.example.eshop.commerce.vector;

import com.google.genai.Client;
import com.google.genai.types.ClientOptions;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;
import okhttp3.OkHttpClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.google.genai.embedding.GoogleGenAiEmbeddingConnectionDetails;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

@Configuration(proxyBeanMethods = false)
@Conditional(GeminiEmbeddingConfiguration.VectorEmbeddingConfigured.class)
class GeminiEmbeddingConfiguration {
    @Bean(destroyMethod = "close")
    Client googleGenAiClient(
            @Value("${spring.ai.google.genai.embedding.api-key:${GEMINI_API_KEY:}}") String apiKey) {
        var clientOptions = ClientOptions.builder()
                .customHttpClient(googleGenAiHttpClient())
                .build();
        return Client.builder()
                .apiKey(apiKey)
                .httpOptions(googleGenAiHttpOptions())
                .clientOptions(clientOptions)
                .build();
    }

    static OkHttpClient googleGenAiHttpClient() {
        return new OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build();
    }

    static HttpOptions googleGenAiHttpOptions() {
        return HttpOptions.builder()
                .baseUrl("https://generativelanguage.googleapis.com/")
                .timeout(12_000)
                .retryOptions(HttpRetryOptions.builder().attempts(1).build())
                .build();
    }

    @Bean
    EmbeddingModel googleGenAiEmbeddingModel(
            Client genAiClient,
            @Value("${spring.ai.google.genai.embedding.api-key:${GEMINI_API_KEY:}}") String apiKey,
            @Value("${spring.ai.google.genai.embedding.text.model:gemini-embedding-001}") String model,
            @Value("${spring.ai.google.genai.embedding.text.dimensions:768}") int dimensions) {
        var connection = GoogleGenAiEmbeddingConnectionDetails.builder()
                .apiKey(apiKey)
                .genAiClient(genAiClient)
                .build();
        var options = GoogleGenAiTextEmbeddingOptions.builder()
                .model(model)
                .taskType(GoogleGenAiTextEmbeddingOptions.TaskType.SEMANTIC_SIMILARITY)
                .dimensions(dimensions)
                .autoTruncate(true)
                .build();
        return new GoogleGenAiTextEmbeddingModel(connection, options);
    }

    static class VectorEmbeddingConfigured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            Environment environment = context.getEnvironment();
            boolean enabled = environment.getProperty("commerce.vector.enabled", Boolean.class,
                    environment.getProperty("VECTOR_ENABLED", Boolean.class, false));
            String apiKey = environment.getProperty("spring.ai.google.genai.embedding.api-key");
            if (!StringUtils.hasText(apiKey)) apiKey = environment.getProperty("GEMINI_API_KEY");
            return enabled && StringUtils.hasText(apiKey);
        }
    }
}
