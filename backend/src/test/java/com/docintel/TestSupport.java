package com.docintel;

import com.docintel.config.AppProperties;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

/** Shared test configuration – the same defaults as application.yml, without a Spring context. */
public final class TestSupport {

    private TestSupport() {
    }

    public static AppProperties props() {
        return new AppProperties(
                new AppProperties.Storage("target/test-uploads", 209_715_200L),
                new AppProperties.Ocr("./tessdata", "eng", 300, 2, 30, 70, 4),
                new AppProperties.Llm("test-key", "http://localhost:1", "test-model", 0.0,
                        "test-embedding", 1536, 2, 0, Duration.ofSeconds(5), 24_000),
                new AppProperties.Jobs(1, 3, Duration.ofSeconds(1), Duration.ofMinutes(20), Duration.ofSeconds(10), true),
                new AppProperties.Security("", List.of("http://localhost:3000")),
                new AppProperties.Validation(new BigDecimal("0.02"), new BigDecimal("0.001"), 0.7));
    }
}
