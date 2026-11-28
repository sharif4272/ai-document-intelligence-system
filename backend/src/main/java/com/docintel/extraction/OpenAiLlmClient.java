package com.docintel.extraction;

import com.docintel.common.ProcessingException;
import com.docintel.config.AppProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * OpenAI REST client (Chat Completions with Structured Outputs + Embeddings), built on Spring's RestClient.
 *
 * <p>Reliability features:
 * <ul>
 *   <li>a semaphore caps concurrent requests (protects rate limits and cost)</li>
 *   <li>429 / 5xx / network errors are retried with exponential backoff + jitter, honouring Retry-After</li>
 *   <li>4xx errors such as an invalid key fail fast with a clear, non-retryable message</li>
 * </ul>
 */
@Component
public class OpenAiLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiLlmClient.class);

    private final AppProperties.Llm config;
    private final ObjectMapper mapper;
    private final RestClient http;
    private final Semaphore permits;

    public OpenAiLlmClient(AppProperties props, ObjectMapper mapper) {
        this.config = props.llm();
        this.mapper = mapper;
        this.permits = new Semaphore(config.maxConcurrency());

        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(config.timeout());

        this.http = RestClient.builder()
                .baseUrl(config.baseUrl())
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + (config.apiKey() == null ? "" : config.apiKey()))
                .build();
    }

    @Override
    public boolean isConfigured() {
        return config.isConfigured();
    }

    @Override
    public LlmResponse completeJson(String systemPrompt, String userPrompt, String schemaName, ObjectNode schema) {
        requireConfigured();

        ObjectNode body = mapper.createObjectNode();
        body.put("model", config.chatModel());
        if (config.temperature() != null) {
            body.put("temperature", config.temperature()); // 0 = most deterministic output
        }
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", systemPrompt);
        messages.addObject().put("role", "user").put("content", userPrompt);

        ObjectNode format = body.putObject("response_format");
        format.put("type", "json_schema");
        ObjectNode jsonSchema = format.putObject("json_schema");
        jsonSchema.put("name", schemaName);
        jsonSchema.put("strict", true);          // the model MUST follow the schema exactly
        jsonSchema.set("schema", schema);

        JsonNode response = withRetry("chat completion", () -> post("/chat/completions", body));

        JsonNode choice = response.path("choices").path(0);
        JsonNode message = choice.path("message");
        if (message.hasNonNull("refusal")) {
            throw ProcessingException.permanent("LLM refused the request: " + message.get("refusal").asText());
        }
        if ("length".equals(choice.path("finish_reason").asText())) {
            throw ProcessingException.permanent("LLM response was cut off (output token limit reached)");
        }
        try {
            JsonNode json = mapper.readTree(message.path("content").asText());
            JsonNode usage = response.path("usage");
            return new LlmResponse(json, usage.path("prompt_tokens").asInt(), usage.path("completion_tokens").asInt());
        } catch (JsonProcessingException e) {
            throw ProcessingException.transientError("LLM returned invalid JSON", e);
        }
    }

    @Override
    public float[] embed(String text) {
        requireConfigured();
        ObjectNode body = mapper.createObjectNode();
        body.put("model", config.embeddingModel());
        body.put("input", text.length() > 8000 ? text.substring(0, 8000) : text); // stay below token limit
        body.put("dimensions", config.embeddingDimensions());

        JsonNode response = withRetry("embedding", () -> post("/embeddings", body));
        JsonNode vector = response.path("data").path(0).path("embedding");
        if (!vector.isArray() || vector.isEmpty()) {
            throw ProcessingException.transientError("Embedding response contained no vector", null);
        }
        float[] result = new float[vector.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = (float) vector.get(i).asDouble();
        }
        return result;
    }

    private JsonNode post(String path, ObjectNode body) {
        return http.post()
                .uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
    }

    /** Runs the call with concurrency limiting and retry/backoff for temporary failures. */
    private JsonNode withRetry(String operation, Supplier<JsonNode> call) {
        permits.acquireUninterruptibly();
        try {
            RuntimeException last = null;
            for (int attempt = 0; attempt <= config.maxRetries(); attempt++) {
                try {
                    return call.get();
                } catch (RestClientResponseException e) {
                    int status = e.getStatusCode().value();
                    if (status == 401 || status == 403) {
                        throw ProcessingException.permanent("LLM API rejected the API key (HTTP " + status + ")", e);
                    }
                    if (status != 429 && status < 500) {
                        // 400 = bad request (e.g. unknown model name): retrying cannot fix it.
                        throw ProcessingException.permanent("LLM API error " + status + ": "
                                + abbreviate(e.getResponseBodyAsString()), e);
                    }
                    last = e;
                    sleep(backoff(attempt, e.getResponseHeaders()), operation, status);
                } catch (ResourceAccessException e) {
                    last = e; // timeout / connection problem
                    sleep(backoff(attempt, null), operation, -1);
                }
            }
            throw ProcessingException.transientError("LLM " + operation + " failed after retries", last);
        } finally {
            permits.release();
        }
    }

    private static Duration backoff(int attempt, HttpHeaders headers) {
        if (headers != null) {
            String retryAfter = headers.getFirst("Retry-After");
            if (retryAfter != null && retryAfter.matches("\\d+")) {
                return Duration.ofSeconds(Math.min(60, Long.parseLong(retryAfter)));
            }
        }
        long base = (long) Math.min(30_000, 1000 * Math.pow(2, attempt));       // 1s, 2s, 4s, 8s ...
        return Duration.ofMillis(base + ThreadLocalRandom.current().nextLong(500)); // + jitter
    }

    private static void sleep(Duration d, String operation, int status) {
        log.warn("LLM {} failed (status {}), retrying in {} ms", operation, status, d.toMillis());
        try {
            Thread.sleep(d);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw ProcessingException.transientError("Interrupted while waiting to retry", ie);
        }
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw ProcessingException.permanent("LLM is not configured: set OPENAI_API_KEY (app.llm.api-key)");
        }
    }

    private static String abbreviate(String s) {
        return s == null ? "" : (s.length() > 300 ? s.substring(0, 300) + "..." : s);
    }
}
