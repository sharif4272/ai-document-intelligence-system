package com.docintel.api.dto;

import com.docintel.document.Document;
import com.docintel.document.DocumentPage;
import com.docintel.invoice.Correction;
import com.docintel.invoice.LineItem;
import com.docintel.invoice.ValidationIssue;
import com.docintel.jobs.ProcessingEvent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * All JSON shapes of the REST API in one file (Java records = immutable, no boilerplate).
 * Entities are never returned directly, so the database model can change without breaking the frontend.
 */
public final class Dtos {

    private Dtos() {
    }

    // ------------------------------------------------------------------ documents

    public record DocumentDto(UUID id, String fileName, String fileType, long sizeBytes, String status,
                              String stage, int progress, Integer pageCount, int invoiceCount, int reviewCount,
                              String errorMessage, Instant createdAt, Instant updatedAt, Instant processedAt) {

        public static DocumentDto from(Document d) {
            return new DocumentDto(d.getId(), d.getOriginalFilename(), d.getFileType().name(), d.getSizeBytes(),
                    d.getStatus().name(), d.getStage(), d.getProgress(), d.getPageCount(), d.getInvoiceCount(),
                    d.getReviewCount(), d.getErrorMessage(), d.getCreatedAt(), d.getUpdatedAt(), d.getProcessedAt());
        }
    }

    /** Small payload for frequent polling of processing progress. */
    public record DocumentStatusDto(UUID id, String status, String stage, int progress, String errorMessage) {

        public static DocumentStatusDto from(Document d) {
            return new DocumentStatusDto(d.getId(), d.getStatus().name(), d.getStage(), d.getProgress(), d.getErrorMessage());
        }
    }

    public record ProcessingEventDto(String stage, String level, String message, Long durationMs, Instant createdAt) {

        public static ProcessingEventDto from(ProcessingEvent e) {
            return new ProcessingEventDto(e.getStage(), e.getLevel(), e.getMessage(), e.getDurationMs(), e.getCreatedAt());
        }
    }

    public record PageDto(int pageNumber, String source, Double ocrConfidence, String text) {

        public static PageDto from(DocumentPage p) {
            return new PageDto(p.getPageNumber(), p.getSource().name(), p.getOcrConfidence(), p.getText());
        }
    }

    // ------------------------------------------------------------------ invoices

    public record InvoiceSummaryDto(UUID id, UUID documentId, String fileName, String invoiceNumber,
                                    LocalDate invoiceDate, String supplierName, String customerName, String currency,
                                    BigDecimal subtotal, BigDecimal tax, BigDecimal total, String status,
                                    Double overallConfidence, int issueCount, Integer pageFrom, Integer pageTo,
                                    String extractionSource, Double score) {}

    public record InvoiceDetailDto(UUID id, UUID documentId, String fileName, int sequenceNo,
                                   Integer pageFrom, Integer pageTo, String extractionSource, String status,
                                   String invoiceNumber, LocalDate invoiceDate, String supplierName,
                                   String customerName, String currency,
                                   BigDecimal subtotal, BigDecimal tax, BigDecimal total,
                                   Double overallConfidence, Map<String, Object> fieldConfidence,
                                   Object evidence, Object suggestions,
                                   List<LineItemDto> lineItems, List<IssueDto> issues, List<CorrectionDto> corrections,
                                   String sourceText, Instant createdAt, Instant updatedAt, Instant reviewedAt) {}

    public record LineItemDto(Integer lineNo, String description, BigDecimal quantity, BigDecimal unitPrice,
                              BigDecimal amount) {

        public static LineItemDto from(LineItem li) {
            return new LineItemDto(li.getLineNo(), li.getDescription(), li.getQuantity(), li.getUnitPrice(), li.getAmount());
        }
    }

    public record IssueDto(String code, String severity, String field, String message) {

        public static IssueDto from(ValidationIssue i) {
            return new IssueDto(i.getCode(), i.getSeverity().name(), i.getField(), i.getMessage());
        }
    }

    public record CorrectionDto(String field, String oldValue, String newValue, String correctedBy, Instant createdAt) {

        public static CorrectionDto from(Correction c) {
            return new CorrectionDto(c.getField(), c.getOldValue(), c.getNewValue(), c.getCorrectedBy(), c.getCreatedAt());
        }
    }

    /**
     * Manual correction. {@code fields} uses the canonical names, e.g.
     * {@code {"total": "1250.00", "invoice_date": "2024-03-01"}}; an empty string clears a value.
     * {@code lineItems}, when present, replaces all line items.
     */
    public record CorrectionRequest(@Size(max = 20) Map<String, String> fields,
                                    @Valid @Size(max = 1000) List<LineItemDto> lineItems,
                                    @Size(max = 100) String correctedBy) {}

    public record ApproveRequest(@Size(max = 100) String reviewedBy) {}

    // ------------------------------------------------------------------ search & misc

    public record PageHitDto(UUID documentId, String fileName, int pageNumber, String snippet, double score) {}

    public record PageResult<T>(List<T> items, int page, int size, long total) {}

    public record StatsDto(Map<String, Long> documentsByStatus, Map<String, Long> invoicesByStatus,
                           long queuedJobs, long runningJobs, long failedJobs) {}

    public record RetryResultDto(int requeued) {}
}
