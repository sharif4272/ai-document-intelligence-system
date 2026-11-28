package com.docintel.validation;

import com.docintel.config.AppProperties;
import com.docintel.document.Document;
import com.docintel.document.DocumentRepository;
import com.docintel.document.FileType;
import com.docintel.extraction.Fields;
import com.docintel.invoice.Invoice;
import com.docintel.invoice.InvoiceRepository;
import com.docintel.invoice.Severity;
import com.docintel.invoice.ValidationIssue;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * STEP 5b – compares an invoice with every other stored invoice that has the same invoice number.
 *
 * <ul>
 *   <li>same supplier, same values, same kind of source → {@code DUPLICATE_INVOICE} (WARNING)</li>
 *   <li>same supplier, same values, other kind of source (PDF ↔ Excel/CSV) → {@code CROSS_SOURCE_VERIFIED} (INFO)</li>
 *   <li>same supplier, but total or date differ (PDF ↔ PDF or PDF ↔ Excel) → {@code CROSS_SOURCE_MISMATCH} (ERROR)</li>
 * </ul>
 * This implements the "PDF–PDF and PDF–Excel cross verification" from the assignment scenario.
 */
@Component
public class DuplicateChecker {

    private final InvoiceRepository invoices;
    private final DocumentRepository documents;
    private final AppProperties.Validation config;

    public DuplicateChecker(InvoiceRepository invoices, DocumentRepository documents, AppProperties props) {
        this.invoices = invoices;
        this.documents = documents;
        this.config = props.validation();
    }

    public List<ValidationIssue> check(Invoice invoice) {
        List<ValidationIssue> issues = new ArrayList<>();
        if (invoice.getInvoiceNumberNorm() == null) {
            return issues;
        }
        UUID selfId = invoice.getId() == null ? new UUID(0, 0) : invoice.getId();
        List<Invoice> sameNumber = invoices.findSameNumber(invoice.getInvoiceNumberNorm(), selfId);

        Map<UUID, FileType> fileTypes = new HashMap<>();
        FileType ownType = fileType(invoice.getDocumentId(), fileTypes);

        for (Invoice other : sameNumber) {
            if (!sameSupplier(invoice.getSupplierNorm(), other.getSupplierNorm())) {
                continue; // same number from a different supplier is legitimate
            }
            FileType otherType = fileType(other.getDocumentId(), fileTypes);
            String otherFile = describe(other);

            List<String> differences = differences(invoice, other);
            if (!differences.isEmpty()) {
                issues.add(new ValidationIssue(IssueCode.CROSS_SOURCE_MISMATCH, Severity.ERROR, Fields.TOTAL,
                        "Invoice " + invoice.getInvoiceNumber() + " also appears in " + otherFile
                                + " with different values: " + String.join("; ", differences)));
            } else if (family(ownType) != family(otherType)) {
                issues.add(new ValidationIssue(IssueCode.CROSS_SOURCE_VERIFIED, Severity.INFO, null,
                        "Cross-verified: matches the same invoice in " + otherFile));
            } else if (!Objects.equals(invoice.getDocumentId(), other.getDocumentId())
                    || !Objects.equals(invoice.getPageFrom(), other.getPageFrom())) {
                issues.add(new ValidationIssue(IssueCode.DUPLICATE_INVOICE, Severity.WARNING, Fields.INVOICE_NUMBER,
                        "Possible duplicate of the invoice in " + otherFile));
            }
        }
        return issues;
    }

    private List<String> differences(Invoice a, Invoice b) {
        List<String> diffs = new ArrayList<>();
        if (a.getTotal() != null && b.getTotal() != null && !approxEqual(a.getTotal(), b.getTotal())) {
            diffs.add("total " + a.getTotal().toPlainString() + " vs " + b.getTotal().toPlainString());
        }
        if (a.getInvoiceDate() != null && b.getInvoiceDate() != null && !a.getInvoiceDate().equals(b.getInvoiceDate())) {
            diffs.add("date " + a.getInvoiceDate() + " vs " + b.getInvoiceDate());
        }
        if (a.getTax() != null && b.getTax() != null && !approxEqual(a.getTax(), b.getTax())) {
            diffs.add("tax " + a.getTax().toPlainString() + " vs " + b.getTax().toPlainString());
        }
        if (a.getCurrency() != null && b.getCurrency() != null && !a.getCurrency().equals(b.getCurrency())) {
            diffs.add("currency " + a.getCurrency() + " vs " + b.getCurrency());
        }
        return diffs;
    }

    /** Unknown supplier on either side → compare by invoice number only. */
    private static boolean sameSupplier(String a, String b) {
        return a == null || b == null || a.equals(b) || a.contains(b) || b.contains(a);
    }

    /** Spreadsheets vs. "paper-like" documents (PDF and images). */
    private static boolean family(FileType type) {
        return type != null && type.isSpreadsheet();
    }

    private FileType fileType(UUID documentId, Map<UUID, FileType> cache) {
        return cache.computeIfAbsent(documentId,
                id -> documents.findById(id).map(Document::getFileType).orElse(null));
    }

    private String describe(Invoice other) {
        String name = documents.findById(other.getDocumentId()).map(Document::getOriginalFilename).orElse("another document");
        return "'" + name + "'" + (other.getPageFrom() != null ? " (page " + other.getPageFrom() + ")" : "");
    }

    private boolean approxEqual(BigDecimal a, BigDecimal b) {
        BigDecimal allowed = config.absoluteTolerance().max(b.abs().multiply(config.relativeTolerance()));
        return a.subtract(b).abs().compareTo(allowed) <= 0;
    }
}
