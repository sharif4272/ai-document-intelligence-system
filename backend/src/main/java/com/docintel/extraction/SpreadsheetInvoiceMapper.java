package com.docintel.extraction;

import com.docintel.common.DateParser;
import com.docintel.common.MoneyParser;
import com.docintel.extraction.ExtractedInvoice.ExtractedLineItem;
import com.docintel.ingestion.ParsedTable;
import com.docintel.ingestion.ParsedTable.TableRow;
import com.docintel.invoice.ExtractionSource;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * STEP 4b – deterministic extraction from spreadsheets (no LLM, no cost, 100 % reproducible).
 *
 * <p>Column headers are matched against a synonym dictionary ("Inv No", "Invoice #", "Bill Number" →
 * invoice number). Two common layouts are supported:
 * <ul>
 *   <li><b>Invoice register</b> – one row per invoice (number, date, supplier, total ...)</li>
 *   <li><b>Line-item export</b> – one row per line, grouped by invoice number</li>
 * </ul>
 * When the columns cannot be mapped (no invoice-number column), {@link #map} returns empty and the
 * pipeline falls back to the LLM, which reads the sheet as text.
 */
@Component
public class SpreadsheetInvoiceMapper {

    enum Role {
        INVOICE_NUMBER, INVOICE_DATE, SUPPLIER, CUSTOMER, CURRENCY, SUBTOTAL, TAX, TOTAL,
        DESCRIPTION, QUANTITY, UNIT_PRICE, LINE_AMOUNT
    }

    /** Normalised header synonyms (lower-case letters/digits only). Longer synonyms are tried first. */
    private static final Map<String, Role> SYNONYMS = new HashMap<>();

    static {
        add(Role.INVOICE_NUMBER, "invoiceno", "invoicenumber", "invoicenum", "invoiceid", "invoice", "invno", "inv",
                "invnumber", "billno", "billnumber", "receiptno", "receiptnumber", "documentno", "docno", "refno");
        add(Role.INVOICE_DATE, "invoicedate", "invdate", "billdate", "issuedate", "documentdate", "dateofissue", "date");
        add(Role.SUPPLIER, "suppliername", "supplier", "vendorname", "vendor", "sellername", "seller", "issuer",
                "billfrom", "from");
        add(Role.CUSTOMER, "customername", "customer", "clientname", "client", "buyername", "buyer", "billto", "soldto");
        add(Role.CURRENCY, "currencycode", "currency", "ccy", "cur");
        add(Role.SUBTOTAL, "subtotal", "nettotal", "netamount", "amountbeforetax", "taxableamount", "net");
        add(Role.TAX, "taxamount", "vatamount", "gstamount", "salestax", "tax", "vat", "gst");
        add(Role.TOTAL, "grandtotal", "totalamount", "invoicetotal", "invoiceamount", "amountdue", "totaldue",
                "grossamount", "gross", "total");
        add(Role.DESCRIPTION, "itemdescription", "description", "productname", "product", "item", "service",
                "particulars", "details");
        add(Role.QUANTITY, "quantity", "qty", "units");
        add(Role.UNIT_PRICE, "unitprice", "priceperunit", "unitcost", "price", "rate");
        add(Role.LINE_AMOUNT, "lineamount", "linetotal", "extendedprice", "amount", "value");
    }

    private static void add(Role role, String... names) {
        for (String n : names) {
            SYNONYMS.put(n, role);
        }
    }

    private static final List<String> SYNONYMS_LONGEST_FIRST = SYNONYMS.keySet().stream()
            .sorted(Comparator.comparingInt(String::length).reversed()).toList();

    /**
     * @param table      the parsed sheet
     * @param pageNumber page number of this sheet (used as evidence / page reference)
     * @return extracted invoices, or empty when the sheet layout is not recognised
     */
    public Optional<List<ExtractedInvoice>> map(ParsedTable table, int pageNumber) {
        Map<Role, Integer> columns = mapColumns(table.headers());

        boolean lineLevel = columns.containsKey(Role.DESCRIPTION) || columns.containsKey(Role.QUANTITY);
        if (!lineLevel && !columns.containsKey(Role.TOTAL) && columns.containsKey(Role.LINE_AMOUNT)) {
            // Register layout with a generic "Amount" column: that column is the invoice total.
            columns.put(Role.TOTAL, columns.remove(Role.LINE_AMOUNT));
        }
        boolean hasAmount = columns.containsKey(Role.TOTAL) || columns.containsKey(Role.SUBTOTAL)
                || columns.containsKey(Role.LINE_AMOUNT);
        if (!columns.containsKey(Role.INVOICE_NUMBER) || !hasAmount) {
            return Optional.empty();
        }

        // Group rows by invoice number, keeping the original order. Rows without a number continue the
        // previous invoice (typical for line-item exports where the number is only on the first row).
        Map<String, List<TableRow>> groups = new LinkedHashMap<>();
        String currentKey = null;
        for (TableRow row : table.rows()) {
            String number = row.cell(columns.get(Role.INVOICE_NUMBER)).strip();
            if (!number.isEmpty()) {
                currentKey = number;
            }
            if (currentKey != null) {
                groups.computeIfAbsent(currentKey, k -> new ArrayList<>()).add(row);
            }
        }

        // Line-item sheet with only a "Total" column: if it varies inside one invoice it is a per-line total.
        if (lineLevel && !columns.containsKey(Role.LINE_AMOUNT) && columns.containsKey(Role.TOTAL)) {
            int totalCol = columns.get(Role.TOTAL);
            boolean varies = groups.values().stream().anyMatch(rows -> rows.stream()
                    .map(r -> r.cell(totalCol).strip()).filter(v -> !v.isEmpty()).distinct().count() > 1);
            if (varies) {
                columns.put(Role.LINE_AMOUNT, columns.remove(Role.TOTAL));
            }
        }

        List<ExtractedInvoice> invoices = new ArrayList<>();
        for (Map.Entry<String, List<TableRow>> group : groups.entrySet()) {
            invoices.add(toInvoice(group.getKey(), group.getValue(), columns, lineLevel, table, pageNumber));
        }
        return Optional.of(invoices);
    }

    static Map<Role, Integer> mapColumns(List<String> headers) {
        Map<Role, Integer> columns = new EnumMap<>(Role.class);
        for (int i = 0; i < headers.size(); i++) {
            String h = headers.get(i).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
            if (h.isEmpty()) {
                continue;
            }
            // 1) exact match ("invoiceno"), 2) header starts with a synonym ("totalamountusd" → "totalamount")
            Role role = SYNONYMS.get(h);
            if (role == null) {
                role = SYNONYMS_LONGEST_FIRST.stream()
                        .filter(syn -> syn.length() >= 4 && h.startsWith(syn))
                        .map(SYNONYMS::get)
                        .findFirst().orElse(null);
            }
            if (role != null) {
                columns.putIfAbsent(role, i);
            }
        }
        return columns;
    }

    private ExtractedInvoice toInvoice(String number, List<TableRow> rows, Map<Role, Integer> columns,
                                       boolean lineLevel, ParsedTable table, int pageNumber) {
        Map<String, Double> confidence = new HashMap<>();
        Map<String, String> evidence = new LinkedHashMap<>();
        List<String> parseProblems = new ArrayList<>();

        String supplier = firstText(rows, columns.get(Role.SUPPLIER));
        String customer = firstText(rows, columns.get(Role.CUSTOMER));
        String currency = firstText(rows, columns.get(Role.CURRENCY));
        if (currency != null) {
            currency = currency.toUpperCase(Locale.ROOT);
            if (!currency.matches("[A-Z]{3}")) {
                parseProblems.add(Fields.CURRENCY + ": '" + currency + "' is not an ISO 4217 code");
                currency = null;
            }
        }

        LocalDate date = null;
        String rawDate = firstText(rows, columns.get(Role.INVOICE_DATE));
        if (rawDate != null) {
            date = DateParser.parse(rawDate).orElse(null);
            if (date == null) {
                parseProblems.add(Fields.INVOICE_DATE + ": '" + rawDate + "' is not a valid date");
            }
        }

        BigDecimal subtotal = firstAmount(rows, columns.get(Role.SUBTOTAL), Fields.SUBTOTAL, parseProblems);
        BigDecimal tax = firstAmount(rows, columns.get(Role.TAX), Fields.TAX, parseProblems);
        BigDecimal total = firstAmount(rows, columns.get(Role.TOTAL), Fields.TOTAL, parseProblems);

        List<ExtractedLineItem> items = new ArrayList<>();
        if (lineLevel) {
            for (TableRow row : rows) {
                ExtractedLineItem item = new ExtractedLineItem(
                        textAt(row, columns.get(Role.DESCRIPTION)),
                        MoneyParser.parse(textAt(row, columns.get(Role.QUANTITY))),
                        MoneyParser.parse(textAt(row, columns.get(Role.UNIT_PRICE))),
                        MoneyParser.parse(textAt(row, columns.get(Role.LINE_AMOUNT))));
                if (item.description() != null || item.amount() != null) {
                    items.add(item);
                }
            }
        }

        // Deterministic values are exact copies of cells → confidence 1.0 when present, 0 when missing.
        putPresence(confidence, Fields.INVOICE_NUMBER, number);
        putPresence(confidence, Fields.INVOICE_DATE, date);
        putPresence(confidence, Fields.SUPPLIER_NAME, supplier);
        putPresence(confidence, Fields.CUSTOMER_NAME, customer);
        putPresence(confidence, Fields.CURRENCY, currency);
        putPresence(confidence, Fields.SUBTOTAL, subtotal);
        putPresence(confidence, Fields.TAX, tax);
        putPresence(confidence, Fields.TOTAL, total);

        int firstRow = rows.getFirst().rowNumber();
        int lastRow = rows.getLast().rowNumber();
        String where = "Sheet '" + table.sheetName() + "' row" + (firstRow == lastRow ? " " + firstRow : "s " + firstRow + "-" + lastRow);
        Fields.HEADER_FIELDS.forEach(f -> {
            if (confidence.getOrDefault(f, 0.0) > 0) {
                evidence.put(f, where);
            }
        });

        StringBuilder sourceText = new StringBuilder(String.join(" | ", table.headers())).append('\n');
        rows.forEach(r -> sourceText.append(String.join(" | ", r.cells())).append('\n'));

        return new ExtractedInvoice(number.strip(), date, supplier, customer, currency, subtotal, tax, total, items,
                confidence, evidence, List.of(), Map.of(), parseProblems, ExtractionSource.SPREADSHEET,
                pageNumber, pageNumber, sourceText.toString(), null);
    }

    private static void putPresence(Map<String, Double> confidence, String field, Object value) {
        confidence.put(field, value == null ? 0.0 : 1.0);
    }

    private static String textAt(TableRow row, Integer column) {
        if (column == null) {
            return null;
        }
        String v = row.cell(column).strip();
        return v.isEmpty() ? null : v;
    }

    private static String firstText(List<TableRow> rows, Integer column) {
        if (column == null) {
            return null;
        }
        return rows.stream().map(r -> textAt(r, column)).filter(v -> v != null).findFirst().orElse(null);
    }

    private static BigDecimal firstAmount(List<TableRow> rows, Integer column, String field, List<String> parseProblems) {
        String raw = firstText(rows, column);
        if (raw == null) {
            return null;
        }
        BigDecimal value = MoneyParser.parse(raw);
        if (value == null) {
            parseProblems.add(field + ": '" + raw + "' is not a number");
        }
        return value;
    }
}
