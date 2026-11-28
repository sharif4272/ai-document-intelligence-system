package com.docintel.extraction;

import com.docintel.TestSupport;
import com.docintel.common.ProcessingException;
import com.docintel.ingestion.InvoiceSegmenter.Segment;
import com.docintel.ingestion.ParsedTable;
import com.docintel.ingestion.ParsedTable.TableRow;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * AI extraction with a mocked LLM (no network, no cost) and deterministic spreadsheet mapping.
 * The key property tested: values that are not in the document are never accepted.
 */
class ExtractionTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final LlmClient llm = mock(LlmClient.class);
    private final LlmInvoiceExtractor extractor = new LlmInvoiceExtractor(llm, mapper, TestSupport.props());

    private static final String SOURCE = """
            ACME Trading Ltd                       INVOICE
            Invoice No: INV-2024-077               Date: 15/03/2024
            Bill to: Globex Corporation
            Description        Qty   Unit price   Amount
            Cloud hosting        2       100.00   200.00
            Support              1        50.00    50.00
            Subtotal                               250.00
            VAT 15%                                 37.50
            Total (USD)                            287.50
            """;

    @Test
    void extractsAllFieldsWithEvidence() throws Exception {
        when(llm.completeJson(anyString(), anyString(), anyString(), any(ObjectNode.class)))
                .thenReturn(new LlmClient.LlmResponse(mapper.readTree(llmJson("287.50", "INV-2024-077")), 900, 250));

        ExtractedInvoice inv = extractor.extract(new Segment(1, 1, SOURCE)).invoice();

        assertThat(inv.invoiceNumber()).isEqualTo("INV-2024-077");
        assertThat(inv.invoiceDate()).isEqualTo(LocalDate.of(2024, 3, 15));
        assertThat(inv.supplierName()).isEqualTo("ACME Trading Ltd");
        assertThat(inv.currency()).isEqualTo("USD");
        assertThat(inv.total()).isEqualByComparingTo("287.50");
        assertThat(inv.lineItems()).hasSize(2);
        assertThat(inv.ungroundedFields()).isEmpty();
        assertThat(inv.evidence()).containsEntry(Fields.TOTAL, "Total (USD) 287.50");
    }

    @Test
    void hallucinatedValuesAreRemovedAndFlagged() throws Exception {
        // The model "invents" a total and an invoice number that are not printed anywhere.
        JsonNode json = mapper.readTree(llmJson("300.00", "INV-9999"));

        ExtractedInvoice inv = extractor.toInvoice(json, SOURCE, 1, 1);

        assertThat(inv.total()).isNull();
        assertThat(inv.invoiceNumber()).isNull();
        assertThat(inv.ungroundedFields()).contains(Fields.TOTAL, Fields.INVOICE_NUMBER);
        assertThat(inv.suggestions()).containsEntry(Fields.TOTAL, "300.00");
        assertThat(inv.fieldConfidence().get(Fields.TOTAL)).isZero();
    }

    @Test
    void groundingToleratesOcrSeparatorMistakes() {
        GroundingVerifier g = new GroundingVerifier("Subtotal 2,342,31\nTotal 2.459,43");
        assertThat(g.isNumberGrounded(new BigDecimal("2342.31"))).isTrue();   // "2,342,31" misread separators
        assertThat(g.isNumberGrounded(new BigDecimal("2459.43"))).isTrue();   // European style
        assertThat(g.isNumberGrounded(new BigDecimal("9999.99"))).isFalse();
    }

    @Test
    void nonInvoicePagesAreSkipped() throws Exception {
        String json = """
                {"is_invoice": false,
                 "invoice_number": {"value": null, "confidence": 0, "evidence": null},
                 "invoice_date": {"value": null, "confidence": 0, "evidence": null},
                 "supplier_name": {"value": null, "confidence": 0, "evidence": null},
                 "customer_name": {"value": null, "confidence": 0, "evidence": null},
                 "currency": {"value": null, "confidence": 0, "evidence": null},
                 "subtotal": {"value": null, "confidence": 0, "evidence": null},
                 "tax": {"value": null, "confidence": 0, "evidence": null},
                 "total": {"value": null, "confidence": 0, "evidence": null},
                 "line_items": [], "notes": "terms and conditions"}
                """;
        assertThat(extractor.toInvoice(mapper.readTree(json), "Terms and conditions ...", 7, 7)).isNull();
    }

    @Test
    void llmOutageIsRetryable() {
        when(llm.completeJson(anyString(), anyString(), anyString(), any(ObjectNode.class)))
                .thenThrow(ProcessingException.transientError("LLM chat completion failed after retries", null));
        assertThatThrownBy(() -> extractor.extract(new Segment(1, 1, SOURCE)))
                .isInstanceOf(ProcessingException.class)
                .matches(e -> ((ProcessingException) e).isRetryable());
    }

    @Test
    void schemaIsStrictModeCompatible() {
        ObjectNode schema = InvoiceSchema.build(mapper);
        assertThat(schema.get("additionalProperties").asBoolean()).isFalse();
        assertThat(schema.get("required")).hasSize(schema.get("properties").size());
        assertThat(schema.at("/properties/total/properties/value/type").toString()).contains("number", "null");
    }

    // ------------------------------------------------------------------ spreadsheets

    @Test
    void mapsInvoiceRegisterWithoutLlm() {
        ParsedTable table = new ParsedTable("Register",
                List.of("Invoice No.", "Invoice Date", "Vendor Name", "Customer", "Currency", "Net Amount", "VAT", "Total Amount (USD)"),
                List.of(new TableRow(2, List.of("INV-1", "2024-03-01", "Acme", "Globex", "usd", "100", "15", "115")),
                        new TableRow(3, List.of("INV-2", "15/03/2024", "Beta", "Globex", "USD", "1,000.00", "0", "1,000.00"))));

        List<ExtractedInvoice> invoices = new SpreadsheetInvoiceMapper().map(table, 1).orElseThrow();

        assertThat(invoices).hasSize(2);
        assertThat(invoices.get(0).total()).isEqualByComparingTo("115");
        assertThat(invoices.get(0).currency()).isEqualTo("USD");
        assertThat(invoices.get(1).subtotal()).isEqualByComparingTo(new BigDecimal("1000"));
        assertThat(invoices.get(1).evidence().get(Fields.TOTAL)).isEqualTo("Sheet 'Register' row 3");
    }

    @Test
    void groupsLineItemExportByInvoiceNumber() {
        ParsedTable table = new ParsedTable("Lines",
                List.of("Inv #", "Date", "Supplier", "Description", "Qty", "Unit Price", "Line Total"),
                List.of(new TableRow(2, List.of("A-1", "2024-01-05", "Acme", "Hosting", "2", "10", "20")),
                        new TableRow(3, List.of("", "", "", "Support", "1", "5", "5")),
                        new TableRow(4, List.of("A-2", "2024-01-06", "Acme", "Domain", "1", "12", "12"))));

        List<ExtractedInvoice> invoices = new SpreadsheetInvoiceMapper().map(table, 1).orElseThrow();

        assertThat(invoices).extracting(ExtractedInvoice::invoiceNumber).containsExactly("A-1", "A-2");
        assertThat(invoices.getFirst().lineItems()).hasSize(2);
        assertThat(invoices.getFirst().total()).isNull(); // not printed → not invented
    }

    @Test
    void unknownLayoutFallsBackToLlm() {
        ParsedTable table = new ParsedTable("Misc", List.of("Name", "Age"), List.of());
        assertThat(new SpreadsheetInvoiceMapper().map(table, 1)).isEmpty();
    }

    // ------------------------------------------------------------------ helpers

    private static String llmJson(String total, String number) {
        return """
                {"is_invoice": true,
                 "invoice_number": {"value": "%s", "confidence": 0.98, "evidence": "Invoice No: %s"},
                 "invoice_date":   {"value": "2024-03-15", "confidence": 0.9, "evidence": "Date: 15/03/2024"},
                 "supplier_name":  {"value": "ACME Trading Ltd", "confidence": 0.95, "evidence": "ACME Trading Ltd"},
                 "customer_name":  {"value": "Globex Corporation", "confidence": 0.95, "evidence": "Bill to: Globex Corporation"},
                 "currency":       {"value": "USD", "confidence": 0.9, "evidence": "Total (USD)"},
                 "subtotal":       {"value": 250.00, "confidence": 0.97, "evidence": "Subtotal 250.00"},
                 "tax":            {"value": 37.50, "confidence": 0.97, "evidence": "VAT 15%% 37.50"},
                 "total":          {"value": %s, "confidence": 0.97, "evidence": "Total (USD) 287.50"},
                 "line_items": [
                   {"description": "Cloud hosting", "quantity": 2, "unit_price": 100.00, "amount": 200.00},
                   {"description": "Support", "quantity": 1, "unit_price": 50.00, "amount": 50.00}],
                 "notes": null}
                """.formatted(number, number, total);
    }
}
