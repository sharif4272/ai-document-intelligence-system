package com.docintel.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

/**
 * Strongly-typed application settings, bound from the {@code app.*} section of application.yml.
 * Every value can be overridden with an environment variable, e.g. {@code APP_LLM_API_KEY}.
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Storage storage,
        Ocr ocr,
        Llm llm,
        Jobs jobs,
        Security security,
        Validation validation
) {

    /** Where uploaded files are kept on disk. */
    public record Storage(String directory, long maxFileSizeBytes) {}

    /**
     * OCR settings.
     *
     * @param tessdataPath     folder containing {@code eng.traineddata}
     * @param language         Tesseract language code(s), e.g. "eng"
     * @param dpi              resolution used when rendering scanned PDF pages
     * @param maxParallel      max OCR operations at the same time (OCR is CPU-bound)
     * @param minTextChars     a PDF page with fewer characters than this is treated as scanned
     * @param retryBelowConfidence if OCR confidence is below this, try a second preprocessing strategy
     * @param pageSegMode      Tesseract page segmentation mode. 4 = "single column of variable-size text":
     *                         keeps each table row on one line (description, qty, price and amount together),
     *                         which the default automatic layout (3) splits into separate column blocks
     */
    public record Ocr(String tessdataPath, String language, int dpi, int maxParallel,
                      int minTextChars, double retryBelowConfidence, int pageSegMode) {}

    /**
     * LLM provider settings (OpenAI-compatible Chat Completions + Embeddings API).
     *
     * @param temperature optional; leave empty for models that do not accept it
     */
    public record Llm(String apiKey, String baseUrl, String chatModel, Double temperature,
                      String embeddingModel, int embeddingDimensions, int maxConcurrency,
                      int maxRetries, Duration timeout, int maxInputChars) {

        public boolean isConfigured() {
            return apiKey != null && !apiKey.isBlank();
        }
    }

    /**
     * Background job worker settings.
     *
     * @param recoverOnStartup re-queue jobs left RUNNING by a previous run (safe for a single instance;
     *                         set false when several instances share one database)
     */
    public record Jobs(int workerConcurrency, int maxAttempts, Duration pollInterval,
                       Duration staleAfter, Duration baseBackoff, boolean recoverOnStartup) {}

    /** Simple API-key protection and CORS. An empty apiKey disables the check (local development). */
    public record Security(String apiKey, List<String> allowedOrigins) {}

    /**
     * Validation thresholds.
     *
     * @param absoluteTolerance   money difference always accepted (rounding), e.g. 0.02
     * @param relativeTolerance   proportional difference accepted, e.g. 0.001 = 0.1 %
     * @param lowConfidence       fields below this confidence are flagged for review
     */
    public record Validation(BigDecimal absoluteTolerance, BigDecimal relativeTolerance, double lowConfidence) {}
}
