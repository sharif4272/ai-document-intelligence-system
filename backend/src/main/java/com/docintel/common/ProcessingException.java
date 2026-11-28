package com.docintel.common;

/**
 * Error raised while processing a document in the background pipeline.
 *
 * <p>{@code retryable = true} means the failure is probably temporary (network, rate limit, LLM outage)
 * and the job queue will try again with backoff. {@code retryable = false} means retrying cannot help
 * (corrupted file, password-protected PDF, unsupported content) and the document is marked FAILED at once.
 */
public class ProcessingException extends RuntimeException {

    private final boolean retryable;

    public ProcessingException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public ProcessingException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public static ProcessingException permanent(String message) {
        return new ProcessingException(message, false);
    }

    public static ProcessingException permanent(String message, Throwable cause) {
        return new ProcessingException(message, false, cause);
    }

    public static ProcessingException transientError(String message, Throwable cause) {
        return new ProcessingException(message, true, cause);
    }

    public boolean isRetryable() {
        return retryable;
    }
}
