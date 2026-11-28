package com.docintel.extraction;

import com.docintel.common.DateParser;
import com.docintel.common.MoneyParser;
import com.docintel.config.AppProperties;
import com.docintel.extraction.ExtractedInvoice.ExtractedLineItem;
import com.docintel.ingestion.InvoiceSegmenter.Segment;
import com.docintel.invoice.ExtractionSource;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * STEP 4a – extracts one invoice from a text segment with the LLM, then cleans and verifies the answer.
 *
 * <pre>
 *   segment text ──► LLM (strict JSON schema) ──► normalise values ──► grounding check ──► ExtractedInvoice
 * </pre>
 */
@Service
public class LlmInvoiceExtractor {

    private final LlmClient llm;
    private final ObjectNode schema;
    private final int maxInputChars;

    public LlmInvoiceExtractor(LlmClient llm, ObjectMapper mapper, AppProperties props) {
        this.llm = llm;
        this.schema = InvoiceSchema.build(mapper);
        this.maxInputChars = props.llm().maxInputChars();
    }

    /** Result plus token usage; {@code invoice} is null when the segment is not an invoice. */
    public record Result(ExtractedInvoice invoice, int promptTokens, int completionTokens) {}

    public Result extract(Segment segment) {
        String text = segment.text().length() > maxInputChars
                ? segment.text().substring(0, maxInputChars) + "\n[... truncated ...]"
                : segment.text();

        LlmClient.LlmResponse response = llm.completeJson(
                ExtractionPrompts.SYSTEM,
                ExtractionPrompts.user(segment.fromPage(), segment.toPage(), text),
                InvoiceSchema.NAME,
                schema.deepCopy());

        ExtractedInvoice invoice = toInvoice(response.json(), segment.text(), segment.fromPage(), segment.toPage());
        return new Result(invoice, response.promptTokens(), response.completionTokens());
    }

    /**
     * Converts the model JSON into an {@link ExtractedInvoice}. Public and side-effect free so it can be
     * unit-tested with hand-written JSON (no API call needed).
     */
    public ExtractedInvoice toInvoice(JsonNode json, String sourceText, Integer pageFrom, Integer pageTo) {
        if (!json.path("is_invoice").asBoolean(true) && allValuesNull(json)) {
            return null; // cover page, terms & conditions, blank separator page ...
        }

        GroundingVerifier grounding = new GroundingVerifier(sourceText);
        Map<String, Double> confidence = new HashMap<>();
        Map<String, String> evidence = new LinkedHashMap<>();
        List<String> ungrounded = new ArrayList<>();
        Map<String, Object> suggestions = new LinkedHashMap<>();
        List<String> parseProblems = new ArrayList<>();

        // ---- text fields ----
        String invoiceNumber = text(json, Fields.INVOICE_NUMBER, confidence, evidence);
        String supplier = text(json, Fields.SUPPLIER_NAME, confidence, evidence);
        String customer = text(json, Fields.CUSTOMER_NAME, confidence, evidence);
        invoiceNumber = keepIfGrounded(Fields.INVOICE_NUMBER, invoiceNumber, grounding.isTextGrounded(invoiceNumber),
                confidence, ungrounded, suggestions);
        supplier = keepIfGrounded(Fields.SUPPLIER_NAME, supplier, grounding.isTextGrounded(supplier),
                confidence, ungrounded, suggestions);
        customer = keepIfGrounded(Fields.CUSTOMER_NAME, customer, grounding.isTextGrounded(customer),
                confidence, ungrounded, suggestions);

        // ---- currency: must be a 3-letter ISO code ----
        String currency = text(json, Fields.CURRENCY, confidence, evidence);
        if (currency != null) {
            currency = currency.toUpperCase(Locale.ROOT);
            if (!currency.matches("[A-Z]{3}")) {
                parseProblems.add(Fields.CURRENCY + ": '" + currency + "' is not an ISO 4217 code");
                currency = null;
                confidence.put(Fields.CURRENCY, 0.0);
            }
        }
        currency = keepIfGrounded(Fields.CURRENCY, currency,
                grounding.isCurrencyGrounded(currency, evidence.get(Fields.CURRENCY)), confidence, ungrounded, suggestions);

        // ---- date ----
        String rawDate = text(json, Fields.INVOICE_DATE, confidence, evidence);
        LocalDate date = null;
        if (rawDate != null) {
            date = DateParser.parse(rawDate).orElse(null);
            if (date == null) {
                parseProblems.add(Fields.INVOICE_DATE + ": '" + rawDate + "' is not a valid date");
                confidence.put(Fields.INVOICE_DATE, 0.0);
            }
        }
        date = keepIfGrounded(Fields.INVOICE_DATE, date,
                grounding.isDateGrounded(date, evidence.get(Fields.INVOICE_DATE)), confidence, ungrounded, suggestions);

        // ---- amounts ----
        BigDecimal subtotal = amount(json, Fields.SUBTOTAL, confidence, evidence, parseProblems);
        BigDecimal tax = amount(json, Fields.TAX, confidence, evidence, parseProblems);
        BigDecimal total = amount(json, Fields.TOTAL, confidence, evidence, parseProblems);
        subtotal = keepIfGrounded(Fields.SUBTOTAL, subtotal, grounding.isNumberGrounded(subtotal), confidence, ungrounded, suggestions);
        tax = keepIfGrounded(Fields.TAX, tax, grounding.isNumberGrounded(tax), confidence, ungrounded, suggestions);
        total = keepIfGrounded(Fields.TOTAL, total, grounding.isNumberGrounded(total), confidence, ungrounded, suggestions);

        // ---- line items: a line whose amount is not in the text is flagged (kept, because the row exists) ----
        List<ExtractedLineItem> items = new ArrayList<>();
        boolean lineProblem = false;
        for (JsonNode row : json.path(Fields.LINE_ITEMS)) {
            ExtractedLineItem item = new ExtractedLineItem(
                    blankToNull(row.path("description").asText(null)),
                    number(row.path("quantity")),
                    number(row.path("unit_price")),
                    number(row.path("amount")));
            if (!grounding.isNumberGrounded(item.amount()) || !grounding.isNumberGrounded(item.unitPrice())) {
                lineProblem = true;
            }
            if (item.description() != null || item.amount() != null) {
                items.add(item);
            }
        }
        if (lineProblem) {
            ungrounded.add(Fields.LINE_ITEMS);
        }

        String notes = blankToNull(json.path("notes").asText(null));
        return new ExtractedInvoice(invoiceNumber, date, supplier, customer, currency, subtotal, tax, total,
                items, confidence, evidence, ungrounded, suggestions, parseProblems,
                ExtractionSource.LLM, pageFrom, pageTo, sourceText, notes);
    }

    // ------------------------------------------------------------------ helpers

    private static String text(JsonNode json, String field, Map<String, Double> confidence, Map<String, String> evidence) {
        JsonNode node = json.path(field);
        String value = blankToNull(node.path("value").asText(null));
        confidence.put(field, value == null ? 0.0 : clamp(node.path("confidence").asDouble(0)));
        String ev = blankToNull(node.path("evidence").asText(null));
        if (ev != null) {
            evidence.put(field, ev);
        }
        return value;
    }

    private BigDecimal amount(JsonNode json, String field, Map<String, Double> confidence,
                              Map<String, String> evidence, List<String> parseProblems) {
        JsonNode node = json.path(field);
        JsonNode valueNode = node.path("value");
        BigDecimal value = number(valueNode);
        if (value == null && valueNode.isTextual() && !valueNode.asText().isBlank()) {
            parseProblems.add(field + ": '" + valueNode.asText() + "' is not a number");
        }
        confidence.put(field, value == null ? 0.0 : clamp(node.path("confidence").asDouble(0)));
        String ev = blankToNull(node.path("evidence").asText(null));
        if (ev != null) {
            evidence.put(field, ev);
        }
        return value;
    }

    private static BigDecimal number(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isNumber()) {
            return node.decimalValue();
        }
        return MoneyParser.parse(node.asText());
    }

    /** Removes a value that is not supported by the source text and records it as a suggestion. */
    private static <T> T keepIfGrounded(String field, T value, boolean grounded, Map<String, Double> confidence,
                                        List<String> ungrounded, Map<String, Object> suggestions) {
        if (value == null || grounded) {
            return value;
        }
        ungrounded.add(field);
        suggestions.put(field, value.toString());
        confidence.put(field, 0.0);
        return null;
    }

    private static boolean allValuesNull(JsonNode json) {
        for (String f : Fields.HEADER_FIELDS) {
            if (!json.path(f).path("value").isNull() && !json.path(f).path("value").isMissingNode()) {
                return false;
            }
        }
        return true;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
