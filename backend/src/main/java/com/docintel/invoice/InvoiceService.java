package com.docintel.invoice;

import com.docintel.api.dto.Dtos.CorrectionDto;
import com.docintel.api.dto.Dtos.CorrectionRequest;
import com.docintel.api.dto.Dtos.InvoiceDetailDto;
import com.docintel.api.dto.Dtos.IssueDto;
import com.docintel.api.dto.Dtos.LineItemDto;
import com.docintel.common.BadRequestException;
import com.docintel.common.DateParser;
import com.docintel.common.MoneyParser;
import com.docintel.common.NotFoundException;
import com.docintel.common.TextNormalizer;
import com.docintel.document.Document;
import com.docintel.document.DocumentRepository;
import com.docintel.extraction.Fields;
import com.docintel.jobs.DocumentStateService;
import com.docintel.search.EmbeddingService;
import com.docintel.validation.ValidationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Human-in-the-loop operations: view an invoice, correct extracted values, approve after review.
 * Every change is recorded in the {@code corrections} audit table and the invoice is re-validated.
 */
@Service
public class InvoiceService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceService.class);

    private final InvoiceRepository invoices;
    private final CorrectionRepository corrections;
    private final DocumentRepository documents;
    private final ValidationService validation;
    private final DocumentStateService state;
    private final EmbeddingService embeddings;

    public InvoiceService(InvoiceRepository invoices, CorrectionRepository corrections, DocumentRepository documents,
                          ValidationService validation, DocumentStateService state, EmbeddingService embeddings) {
        this.invoices = invoices;
        this.corrections = corrections;
        this.documents = documents;
        this.validation = validation;
        this.state = state;
        this.embeddings = embeddings;
    }

    @Transactional(readOnly = true)
    public InvoiceDetailDto getDetail(UUID id) {
        return toDetail(load(id));
    }

    @Transactional
    public InvoiceDetailDto correct(UUID id, CorrectionRequest request) {
        Invoice inv = load(id);
        String by = request.correctedBy() == null || request.correctedBy().isBlank() ? "reviewer" : request.correctedBy().strip();

        Map<String, Object> extraction = new LinkedHashMap<>(inv.getExtraction() == null ? Map.of() : inv.getExtraction());
        List<String> ungrounded = stringList(extraction.get("ungrounded_fields"));
        List<String> parseProblems = stringList(extraction.get("parse_problems"));
        Map<String, Object> confidence = new HashMap<>(inv.getFieldConfidence() == null ? Map.of() : inv.getFieldConfidence());

        if (request.fields() != null) {
            for (Map.Entry<String, String> e : request.fields().entrySet()) {
                String field = e.getKey();
                String newValue = e.getValue() == null || e.getValue().isBlank() ? null : e.getValue().strip();
                String oldValue = currentValue(inv, field);
                apply(inv, field, newValue);
                corrections.save(new Correction(id, field, oldValue, currentValue(inv, field), by));
                confidence.put(field, newValue == null ? 0.0 : 1.0);   // a human-entered value is certain
                ungrounded.remove(field);
                parseProblems.removeIf(p -> p.startsWith(field + ":"));
            }
        }

        if (request.lineItems() != null) {
            int before = inv.getLineItems().size();
            List<LineItem> items = new ArrayList<>();
            int lineNo = 1;
            for (LineItemDto li : request.lineItems()) {
                items.add(new LineItem(lineNo++, li.description(), li.quantity(), li.unitPrice(), li.amount()));
            }
            inv.replaceLineItems(items);
            corrections.save(new Correction(id, Fields.LINE_ITEMS, before + " item(s)", items.size() + " item(s)", by));
            ungrounded.remove(Fields.LINE_ITEMS);
        }

        extraction.put("ungrounded_fields", ungrounded);
        extraction.put("parse_problems", parseProblems);
        inv.setExtraction(extraction);
        inv.setFieldConfidence(confidence);
        inv.setOverallConfidence(Fields.HEADER_FIELDS.stream()
                .mapToDouble(f -> confidence.get(f) instanceof Number n ? n.doubleValue() : 0.0)
                .average().orElse(0));

        validation.validate(inv);
        invoices.save(inv);
        state.refreshCounts(inv.getDocumentId());
        return toDetail(inv);
    }

    @Transactional
    public InvoiceDetailDto approve(UUID id, String reviewedBy) {
        Invoice inv = load(id);
        String by = reviewedBy == null || reviewedBy.isBlank() ? "reviewer" : reviewedBy.strip();
        corrections.save(new Correction(id, "status", inv.getStatus().name(), InvoiceStatus.APPROVED.name(), by));
        inv.setStatus(InvoiceStatus.APPROVED);
        inv.setReviewedAt(Instant.now());
        state.refreshCounts(inv.getDocumentId());
        return toDetail(inv);
    }

    /** Refreshes the semantic-search vector after a correction (separate, short transaction). */
    @Transactional
    public void reindex(UUID id) {
        try {
            embeddings.index(load(id));
        } catch (RuntimeException e) {
            log.warn("Re-indexing invoice {} failed: {}", id, e.getMessage());
        }
    }

    // ------------------------------------------------------------------ helpers

    private void apply(Invoice inv, String field, String value) {
        switch (field) {
            case Fields.INVOICE_NUMBER -> {
                inv.setInvoiceNumber(value);
                inv.setInvoiceNumberNorm(TextNormalizer.invoiceNumber(value));
            }
            case Fields.INVOICE_DATE -> inv.setInvoiceDate(value == null ? null : DateParser.parse(value)
                    .orElseThrow(() -> new BadRequestException("Invalid date: '" + value + "' (use YYYY-MM-DD)")));
            case Fields.SUPPLIER_NAME -> {
                inv.setSupplierName(value);
                inv.setSupplierNorm(TextNormalizer.company(value));
            }
            case Fields.CUSTOMER_NAME -> inv.setCustomerName(value);
            case Fields.CURRENCY -> {
                String code = value == null ? null : value.toUpperCase(Locale.ROOT);
                if (code != null && !code.matches("[A-Z]{3}")) {
                    throw new BadRequestException("Currency must be a 3-letter ISO code, e.g. USD");
                }
                inv.setCurrency(code);
            }
            case Fields.SUBTOTAL -> inv.setSubtotal(amount(field, value));
            case Fields.TAX -> inv.setTax(amount(field, value));
            case Fields.TOTAL -> inv.setTotal(amount(field, value));
            default -> throw new BadRequestException("Unknown field '" + field + "'. Allowed: " + Fields.HEADER_FIELDS);
        }
    }

    private static BigDecimal amount(String field, String value) {
        if (value == null) {
            return null;
        }
        BigDecimal parsed = MoneyParser.parse(value);
        if (parsed == null) {
            throw new BadRequestException("Invalid number for " + field + ": '" + value + "'");
        }
        return parsed;
    }

    private static String currentValue(Invoice inv, String field) {
        Object v = switch (field) {
            case Fields.INVOICE_NUMBER -> inv.getInvoiceNumber();
            case Fields.INVOICE_DATE -> inv.getInvoiceDate();
            case Fields.SUPPLIER_NAME -> inv.getSupplierName();
            case Fields.CUSTOMER_NAME -> inv.getCustomerName();
            case Fields.CURRENCY -> inv.getCurrency();
            case Fields.SUBTOTAL -> inv.getSubtotal() == null ? null : inv.getSubtotal().toPlainString();
            case Fields.TAX -> inv.getTax() == null ? null : inv.getTax().toPlainString();
            case Fields.TOTAL -> inv.getTotal() == null ? null : inv.getTotal().toPlainString();
            default -> null;
        };
        return v == null ? null : v.toString();
    }

    private InvoiceDetailDto toDetail(Invoice inv) {
        String fileName = documents.findById(inv.getDocumentId()).map(Document::getOriginalFilename).orElse(null);
        Map<String, Object> extraction = inv.getExtraction() == null ? Map.of() : inv.getExtraction();
        return new InvoiceDetailDto(inv.getId(), inv.getDocumentId(), fileName, inv.getSequenceNo(),
                inv.getPageFrom(), inv.getPageTo(), inv.getExtractionSource().name(), inv.getStatus().name(),
                inv.getInvoiceNumber(), inv.getInvoiceDate(), inv.getSupplierName(), inv.getCustomerName(),
                inv.getCurrency(), inv.getSubtotal(), inv.getTax(), inv.getTotal(),
                inv.getOverallConfidence(), inv.getFieldConfidence(),
                extraction.get("evidence"), extraction.get("suggestions"),
                inv.getLineItems().stream().map(LineItemDto::from).toList(),
                inv.getIssues().stream().map(IssueDto::from).toList(),
                corrections.findByInvoiceIdOrderByCreatedAtDesc(inv.getId()).stream().map(CorrectionDto::from).toList(),
                inv.getSourceText(), inv.getCreatedAt(), inv.getUpdatedAt(), inv.getReviewedAt());
    }

    private Invoice load(UUID id) {
        return invoices.findById(id).orElseThrow(() -> new NotFoundException("Invoice " + id + " not found"));
    }

    private static List<String> stringList(Object value) {
        List<String> list = new ArrayList<>();
        if (value instanceof Collection<?> c) {
            c.forEach(o -> list.add(String.valueOf(o)));
        }
        return list;
    }
}
