package com.docintel.extraction;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Provider-independent LLM interface. The default implementation talks to the OpenAI API, but any
 * OpenAI-compatible endpoint (Azure OpenAI, Ollama, vLLM, Groq, ...) works by changing {@code app.llm.base-url}.
 * Unit tests replace this interface with a mock, so no real API calls (or costs) happen during tests.
 */
public interface LlmClient {

    boolean isConfigured();

    /**
     * Sends a prompt and forces the answer to match the given JSON schema (OpenAI "Structured Outputs").
     */
    LlmResponse completeJson(String systemPrompt, String userPrompt, String schemaName, ObjectNode schema);

    /** Returns the embedding vector for semantic search. */
    float[] embed(String text);

    /** Parsed JSON answer plus token usage (reported in the evaluation for cost estimation). */
    record LlmResponse(JsonNode json, int promptTokens, int completionTokens) {}
}
