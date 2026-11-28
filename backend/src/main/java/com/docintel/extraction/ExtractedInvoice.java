package com.docintel.extraction;

import com.docintel.invoice.ExtractionSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Result of STEP 4 (extraction) for one invoice, before it is stored.
 * Independent of JPA so extractors can be unit-tested without a database.
 *
 * <p>Fields are {@code null} when the value was not found – values are never invented.
 *
 * @param fieldConfidence  confidence 0..1 per field name (see {@link Fields})
 * @param evidence         exact text snippet / cell reference each value came from
 * @param ungroundedFields fields whose AI value could not be found in the source text (value removed)
 * @param suggestions      the removed AI values, kept so a reviewer can see what the model proposed
 * @param parseProblems    values present in the document but not parseable (e.g. "total: 'N/A'")
 */
public record ExtractedInvoice(
        String invoiceNumber,
        LocalDate invoiceDate,
        String supplierName,
        String customerName,
        String currency,
        BigDecimal subtotal,
        BigDecimal tax,
        BigDecimal total,
        List<ExtractedLineItem> lineItems,
        Map<String, Double> fieldConfidence,
        Map<String, String> evidence,
        List<String> ungroundedFields,
        Map<String, Object> suggestions,
        List<String> parseProblems,
        ExtractionSource source,
        Integer pageFrom,
        Integer pageTo,
        String sourceText,
        String notes
) {

    /** One invoice line. Any value may be null when the cell is empty. */
    public record ExtractedLineItem(String description, BigDecimal quantity, BigDecimal unitPrice, BigDecimal amount) {}

    /** Average confidence over the header fields; a missing field counts as 0. */
    public double overallConfidence() {
        return Fields.HEADER_FIELDS.stream()
                .mapToDouble(f -> fieldConfidence.getOrDefault(f, 0.0))
                .average()
                .orElse(0);
    }
}
