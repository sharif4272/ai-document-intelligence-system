package com.docintel;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point of the Document Intelligence backend.
 *
 * <p>Processing flow (each step lives in its own package):
 * <ol>
 *   <li>{@code api}        – REST endpoints receive uploads and queries</li>
 *   <li>{@code document}   – files are stored and a {@code Document} row is created</li>
 *   <li>{@code jobs}       – a durable PostgreSQL job queue runs the pipeline in the background</li>
 *   <li>{@code ingestion}  – PDF text / OCR / Excel / CSV are turned into pages and tables</li>
 *   <li>{@code extraction} – invoice fields are extracted (deterministic mapping or LLM)</li>
 *   <li>{@code validation} – business rules, duplicate detection, cross-source checks</li>
 *   <li>{@code search}     – keyword (full-text) and semantic (pgvector) search</li>
 * </ol>
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class DocIntelApplication {

    public static void main(String[] args) {
        SpringApplication.run(DocIntelApplication.class, args);
    }
}
