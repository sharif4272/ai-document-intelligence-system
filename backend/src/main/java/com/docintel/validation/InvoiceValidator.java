package com.docintel.validation;

import com.docintel.config.AppProperties;
import com.docintel.extraction.Fields;
import com.docintel.invoice.Invoice;
import com.docintel.invoice.LineItem;
import com.docintel.invoice.Severity;
import com.docintel.invoice.ValidationIssue;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * STEP 5a – business-rule validation of a single invoice (pure logic, no database access).
 *
 * <table>
 *   <tr><th>Rule</th><th>Severity</th></tr>
 *   <tr><td>invoice number, date, supplier or total missing</td><td>ERROR</td></tr>
 *   <tr><td>customer, currency, subtotal or tax missing</td><td>WARNING</td></tr>
 *   <tr><td>value present but not parseable</td><td>ERROR</td></tr>
 *   <tr><td>subtotal + tax ≠ total</td><td>ERROR</td></tr>
 *   <tr><td>sum of line items ≠ subtotal</td><td>ERROR</td></tr>
 *   <tr><td>quantity × unit price ≠ line amount</td><td>WARNING</td></tr>
 *   <tr><td>negative / zero amounts, tax &gt; subtotal, future or implausible dates</td><td>WARNING</td></tr>
 *   <tr><td>low confidence or AI value not found in the document</td><td>WARNING</td></tr>
 * </table>
 * Money comparisons use a tolerance (absolute 0.02 or 0.1 %) so rounding differences are not flagged.
 */
@Component
public class InvoiceValidator {

    private static final LocalDate EARLIEST_PLAUSIBLE = LocalDate.of(2000, 1, 1);

    private final AppProperties.Validation config;
    private final Clock clock;

    public InvoiceValidator(AppProperties props, Clock clock) {
        this.config = props.validation();
        this.clock = clock;
    }

    public List<ValidationIssue> validate(Invoice inv) {
        List<ValidationIssue> issues = new ArrayList<>();

        // ---- 1. required fields ----
        requireField(issues, Fields.INVOICE_NUMBER, inv.getInvoiceNumber(), Severity.ERROR);
        requireField(issues, Fields.INVOICE_DATE, inv.getInvoiceDate(), Severity.ERROR);
        requireField(issues, Fields.SUPPLIER_NAME, inv.getSupplierName(), Severity.ERROR);
        requireField(issues, Fields.TOTAL, inv.getTotal(), Severity.ERROR);
        requireField(issues, Fields.CUSTOMER_NAME, inv.getCustomerName(), Severity.WARNING);
        requireField(issues, Fields.CURRENCY, inv.getCurrency(), Severity.WARNING);
        requireField(issues, Fields.SUBTOTAL, inv.getSubtotal(), Severity.WARNING);
        requireField(issues, Fields.TAX, inv.getTax(), Severity.WARNING);

        // ---- 2. values the extractor could not parse ----
        for (String problem : listFromExtraction(inv, "parse_problems")) {
            String field = problem.contains(":") ? problem.substring(0, problem.indexOf(':')) : null;
            issues.add(new ValidationIssue(IssueCode.INVALID_VALUE, Severity.ERROR, field, problem));
        }

        // ---- 3. amount sanity ----
        checkNotNegative(issues, Fields.SUBTOTAL, inv.getSubtotal());
        checkNotNegative(issues, Fields.TAX, inv.getTax());
        checkNotNegative(issues, Fields.TOTAL, inv.getTotal());
        if (inv.getTotal() != null && inv.getTotal().signum() == 0) {
            issues.add(new ValidationIssue(IssueCode.ZERO_TOTAL, Severity.WARNING, Fields.TOTAL, "Invoice total is zero"));
        }
        if (inv.getTax() != null && inv.getSubtotal() != null && inv.getSubtotal().signum() > 0
                && inv.getTax().compareTo(inv.getSubtotal()) > 0) {
            issues.add(new ValidationIssue(IssueCode.TAX_EXCEEDS_SUBTOTAL, Severity.WARNING, Fields.TAX,
                    "Tax (" + fmt(inv.getTax()) + ") is larger than the subtotal (" + fmt(inv.getSubtotal()) + ")"));
        }

        // ---- 4. arithmetic consistency ----
        checkTotals(issues, inv);
        checkLineItems(issues, inv);

        // ---- 5. dates ----
        if (inv.getInvoiceDate() != null) {
            LocalDate today = LocalDate.now(clock);
            if (inv.getInvoiceDate().isAfter(today.plusDays(1))) {
                issues.add(new ValidationIssue(IssueCode.FUTURE_DATE, Severity.WARNING, Fields.INVOICE_DATE,
                        "Invoice date " + inv.getInvoiceDate() + " is in the future"));
            } else if (inv.getInvoiceDate().isBefore(EARLIEST_PLAUSIBLE)) {
                issues.add(new ValidationIssue(IssueCode.IMPLAUSIBLE_DATE, Severity.WARNING, Fields.INVOICE_DATE,
                        "Invoice date " + inv.getInvoiceDate() + " is implausibly old"));
            }
        }

        // ---- 6. AI-specific review flags ----
        for (String field : listFromExtraction(inv, "ungrounded_fields")) {
            issues.add(new ValidationIssue(IssueCode.UNGROUNDED_VALUE, Severity.WARNING, field,
                    "The AI proposed a value for '" + field + "' that does not appear in the document; "
                            + "it was not accepted and needs manual review"));
        }
        checkConfidence(issues, inv);

        return issues;
    }

    // ------------------------------------------------------------------ rules

    private void checkTotals(List<ValidationIssue> issues, Invoice inv) {
        BigDecimal subtotal = inv.getSubtotal();
        BigDecimal tax = inv.getTax();
        BigDecimal total = inv.getTotal();
        if (subtotal == null || total == null) {
            return;
        }
        BigDecimal expected = subtotal.add(tax == null ? BigDecimal.ZERO : tax);
        if (!approxEqual(expected, total)) {
            boolean taxMissing = tax == null;
            issues.add(new ValidationIssue(IssueCode.TOTAL_MISMATCH,
                    taxMissing ? Severity.WARNING : Severity.ERROR, Fields.TOTAL,
                    "Subtotal " + fmt(subtotal) + (taxMissing ? "" : " + tax " + fmt(tax))
                            + " = " + fmt(expected) + ", but total is " + fmt(total)
                            + " (difference " + fmt(total.subtract(expected)) + ")"
                            + (taxMissing ? "; tax amount was not found" : "")));
        }
    }

    private void checkLineItems(List<ValidationIssue> issues, Invoice inv) {
        List<LineItem> items = inv.getLineItems();
        if (items.isEmpty()) {
            issues.add(new ValidationIssue(IssueCode.NO_LINE_ITEMS, Severity.INFO, Fields.LINE_ITEMS,
                    "No line items found"));
            return;
        }

        BigDecimal sum = BigDecimal.ZERO;
        boolean allAmountsPresent = true;
        for (LineItem item : items) {
            if (item.getAmount() == null) {
                allAmountsPresent = false;
                continue;
            }
            sum = sum.add(item.getAmount());
            if (item.getQuantity() != null && item.getUnitPrice() != null) {
                BigDecimal expected = item.getQuantity().multiply(item.getUnitPrice());
                if (!approxEqual(expected, item.getAmount())) {
                    issues.add(new ValidationIssue(IssueCode.LINE_ITEM_MATH, Severity.WARNING, Fields.LINE_ITEMS,
                            "Line " + item.getLineNo() + ": " + fmt(item.getQuantity()) + " × " + fmt(item.getUnitPrice())
                                    + " = " + fmt(expected) + ", but amount is " + fmt(item.getAmount())));
                }
            }
        }
        if (!allAmountsPresent) {
            return; // cannot compare a partial sum
        }

        // Compare with the subtotal; if there is no subtotal and no tax, the lines should add up to the total.
        BigDecimal target = inv.getSubtotal();
        String targetName = Fields.SUBTOTAL;
        if (target == null && (inv.getTax() == null || inv.getTax().signum() == 0)) {
            target = inv.getTotal();
            targetName = Fields.TOTAL;
        }
        if (target != null && !approxEqual(sum, target)) {
            issues.add(new ValidationIssue(IssueCode.LINE_ITEMS_SUM_MISMATCH, Severity.ERROR, targetName,
                    "Line items add up to " + fmt(sum) + ", but " + targetName + " is " + fmt(target)
                            + " (difference " + fmt(target.subtract(sum)) + ")"));
        }
    }

    private void checkConfidence(List<ValidationIssue> issues, Invoice inv) {
        Map<String, Object> confidence = inv.getFieldConfidence();
        if (confidence == null) {
            return;
        }
        for (String field : Fields.HEADER_FIELDS) {
            Object raw = confidence.get(field);
            if (raw instanceof Number n && n.doubleValue() > 0 && n.doubleValue() < config.lowConfidence()) {
                issues.add(new ValidationIssue(IssueCode.LOW_CONFIDENCE, Severity.WARNING, field,
                        "Low extraction confidence for '" + field + "' (" + Math.round(n.doubleValue() * 100) + " %)"));
            }
        }
    }

    private static void requireField(List<ValidationIssue> issues, String field, Object value, Severity severity) {
        if (value == null || (value instanceof String s && s.isBlank())) {
            issues.add(new ValidationIssue(IssueCode.MISSING_FIELD, severity, field, "Missing " + field.replace('_', ' ')));
        }
    }

    private static void checkNotNegative(List<ValidationIssue> issues, String field, BigDecimal value) {
        if (value != null && value.signum() < 0) {
            issues.add(new ValidationIssue(IssueCode.NEGATIVE_AMOUNT, Severity.WARNING, field,
                    field + " is negative (" + fmt(value) + ") – credit note?"));
        }
    }

    /** |a − b| ≤ max(absoluteTolerance, relativeTolerance × |b|) */
    boolean approxEqual(BigDecimal a, BigDecimal b) {
        BigDecimal diff = a.subtract(b).abs();
        BigDecimal allowed = config.absoluteTolerance().max(b.abs().multiply(config.relativeTolerance()));
        return diff.compareTo(allowed) <= 0;
    }

    @SuppressWarnings("unchecked")
    private static List<String> listFromExtraction(Invoice inv, String key) {
        if (inv.getExtraction() == null) {
            return List.of();
        }
        Object value = inv.getExtraction().get(key);
        if (value instanceof Collection<?> c) {
            return c.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    private static String fmt(BigDecimal v) {
        return v == null ? "—" : v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
