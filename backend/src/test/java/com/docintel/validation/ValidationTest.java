package com.docintel.validation;

import com.docintel.TestSupport;
import com.docintel.document.Document;
import com.docintel.document.DocumentRepository;
import com.docintel.document.FileType;
import com.docintel.extraction.ExtractedInvoice;
import com.docintel.extraction.ExtractedInvoice.ExtractedLineItem;
import com.docintel.invoice.ExtractionSource;
import com.docintel.invoice.Invoice;
import com.docintel.invoice.InvoiceFactory;
import com.docintel.invoice.InvoiceRepository;
import com.docintel.invoice.InvoiceStatus;
import com.docintel.invoice.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Business rules, duplicate detection and PDF↔Excel cross-verification. */
class ValidationTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-28T00:00:00Z"), ZoneOffset.UTC);
    private final InvoiceValidator validator = new InvoiceValidator(TestSupport.props(), clock);

    @Test
    void consistentInvoicePasses() {
        Invoice inv = invoice("INV-1", "100.00", "15.00", "115.00",
                List.of(line("2", "25", "50"), line("1", "50", "50")));
        assertThat(codes(validator.validate(inv))).isEmpty();
    }

    @Test
    void detectsArithmeticAndMissingFieldProblems() {
        Invoice inv = invoice(null, "100.00", "15.00", "120.00", List.of(line("2", "25", "55")));

        assertThat(codes(validator.validate(inv))).contains(
                IssueCode.MISSING_FIELD,           // no invoice number
                IssueCode.TOTAL_MISMATCH,          // 100 + 15 ≠ 120
                IssueCode.LINE_ITEM_MATH,          // 2 × 25 ≠ 55
                IssueCode.LINE_ITEMS_SUM_MISMATCH  // 55 ≠ 100
        );
    }

    @Test
    void roundingDifferencesAreTolerated() {
        Invoice inv = invoice("INV-2", "33.33", "6.67", "40.01", List.of(line("1", "33.33", "33.33")));
        assertThat(codes(validator.validate(inv))).doesNotContain(IssueCode.TOTAL_MISMATCH);
    }

    @Test
    void futureDateAndLowConfidenceAreFlagged() {
        Invoice inv = invoice("INV-3", "10", "0", "10", List.of(line("1", "10", "10")));
        inv.setInvoiceDate(LocalDate.of(2030, 1, 1));
        inv.getFieldConfidence().put("total", 0.4);
        assertThat(codes(validator.validate(inv))).contains(IssueCode.FUTURE_DATE, IssueCode.LOW_CONFIDENCE);
    }

    // ------------------------------------------------------------------ duplicates / cross-source

    @Test
    void pdfAndExcelWithSameValuesAreCrossVerified() {
        Fixture f = new Fixture(FileType.PDF, FileType.XLSX);
        Invoice pdf = f.invoice(f.pdfDoc, "115.00");
        Invoice excel = f.invoice(f.otherDoc, "115.00");
        when(f.invoices.findSameNumber(eq("INV1"), any())).thenReturn(List.of(excel));

        assertThat(codes(f.checker.check(pdf))).containsExactly(IssueCode.CROSS_SOURCE_VERIFIED);
    }

    @Test
    void pdfAndExcelWithDifferentTotalsAreAnError() {
        Fixture f = new Fixture(FileType.PDF, FileType.XLSX);
        Invoice pdf = f.invoice(f.pdfDoc, "115.00");
        Invoice excel = f.invoice(f.otherDoc, "151.00");
        when(f.invoices.findSameNumber(eq("INV1"), any())).thenReturn(List.of(excel));

        assertThat(codes(f.checker.check(pdf))).containsExactly(IssueCode.CROSS_SOURCE_MISMATCH);
    }

    @Test
    void samePdfInvoiceTwiceIsADuplicate() {
        Fixture f = new Fixture(FileType.PDF, FileType.PDF);
        Invoice a = f.invoice(f.pdfDoc, "115.00");
        Invoice b = f.invoice(f.otherDoc, "115.00");
        when(f.invoices.findSameNumber(eq("INV1"), any())).thenReturn(List.of(b));

        assertThat(codes(f.checker.check(a))).containsExactly(IssueCode.DUPLICATE_INVOICE);
    }

    @Test
    void statusFollowsIssues() {
        Fixture f = new Fixture(FileType.PDF, FileType.PDF);
        when(f.invoices.findSameNumber(any(), any())).thenReturn(List.of());
        ValidationService service = new ValidationService(validator, f.checker);

        Invoice good = invoice("INV-1", "100.00", "15.00", "115.00", List.of(line("1", "100", "100")));
        service.validate(good);
        assertThat(good.getStatus()).isEqualTo(InvoiceStatus.VALIDATED);

        Invoice bad = invoice("INV-1", "100.00", "15.00", "999.00", List.of(line("1", "100", "100")));
        service.validate(bad);
        assertThat(bad.getStatus()).isEqualTo(InvoiceStatus.NEEDS_REVIEW);
    }

    // ------------------------------------------------------------------ helpers

    private static List<String> codes(List<ValidationIssue> issues) {
        return issues.stream()
                .filter(i -> !i.getCode().equals(IssueCode.NO_LINE_ITEMS))
                .map(ValidationIssue::getCode).toList();
    }

    private static ExtractedLineItem line(String qty, String price, String amount) {
        return new ExtractedLineItem("item", new BigDecimal(qty), new BigDecimal(price), new BigDecimal(amount));
    }

    static Invoice invoice(String number, String subtotal, String tax, String total, List<ExtractedLineItem> lines) {
        Map<String, Double> conf = new HashMap<>();
        for (String f : List.of("invoice_number", "invoice_date", "supplier_name", "customer_name", "currency",
                "subtotal", "tax", "total")) {
            conf.put(f, 0.95);
        }
        ExtractedInvoice x = new ExtractedInvoice(number, LocalDate.of(2024, 3, 1), "Acme Ltd", "Globex", "USD",
                new BigDecimal(subtotal), new BigDecimal(tax), new BigDecimal(total), lines, conf, Map.of(),
                List.of(), Map.of(), List.of(), ExtractionSource.LLM, 1, 1, "source", null);
        return InvoiceFactory.create(UUID.randomUUID(), 1, x);
    }

    /** Two documents of given types plus mocked repositories. */
    private static final class Fixture {
        final InvoiceRepository invoices = mock(InvoiceRepository.class);
        final DocumentRepository documents = mock(DocumentRepository.class);
        final DuplicateChecker checker = new DuplicateChecker(invoices, documents, TestSupport.props());
        final UUID pdfDoc = UUID.randomUUID();
        final UUID otherDoc = UUID.randomUUID();

        Fixture(FileType first, FileType second) {
            when(documents.findById(pdfDoc)).thenReturn(Optional.of(doc(first, "a." + first.name().toLowerCase())));
            when(documents.findById(otherDoc)).thenReturn(Optional.of(doc(second, "b." + second.name().toLowerCase())));
        }

        Invoice invoice(UUID documentId, String total) {
            Invoice inv = ValidationTest.invoice("INV-1", total, "0", total, List.of());
            inv.setDocumentId(documentId);
            return inv;
        }

        private static Document doc(FileType type, String name) {
            Document d = new Document();
            d.setFileType(type);
            d.setOriginalFilename(name);
            return d;
        }
    }
}
