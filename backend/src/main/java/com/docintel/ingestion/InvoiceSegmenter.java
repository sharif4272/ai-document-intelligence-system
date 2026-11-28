package com.docintel.ingestion;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits a multi-page document into invoice-sized segments.
 *
 * <p>A 1000-page PDF is usually a batch of many invoices. Sending the whole file to the LLM would be
 * slow, expensive and inaccurate, so we first find where each invoice starts and ends:
 * <ol>
 *   <li>"Page 1 of N" starts a new invoice; "Page k of N" (k &gt; 1) continues the current one.</li>
 *   <li>Otherwise, a page whose invoice number differs from the current segment's starts a new invoice.</li>
 *   <li>A page without any marker is treated as a continuation (e.g. a long line-item table) – unless the
 *       previous page was the last one of its invoice ("Page N of N"); then it starts a new segment
 *       (e.g. a terms &amp; conditions page, which the LLM later reports as "not an invoice").</li>
 *   <li>If no markers exist at all, small files (≤ 3 pages) are one invoice; larger files are split per page
 *       (typical for scanned receipt batches).</li>
 * </ol>
 * Segments are capped at {@value #MAX_PAGES_PER_SEGMENT} pages to protect LLM input size.
 */
@Component
public class InvoiceSegmenter {

    static final int MAX_PAGES_PER_SEGMENT = 8;

    /** "Invoice No: INV-2024-001", "Invoice # 4471", "INVOICE NUMBER 88/2024" – value must contain a digit. */
    private static final Pattern INVOICE_NUMBER = Pattern.compile(
            "(?i)\\b(?:invoice|bill|receipt)\\s*(?:no\\.?|number|num|#|id)?\\s*[:;#.,]?\\s*"
                    + "((?=[A-Z0-9\\-/_.]*\\d)[A-Z0-9][A-Z0-9\\-/_.]{1,30})");

    /** "Page 2 of 3", also common OCR variants such as "Page 2 0f 3" or "Page2/3". */
    private static final Pattern PAGE_X_OF_Y = Pattern.compile("(?i)\\bpage\\s*(\\d{1,4})\\s*(?:of|0f|/)\\s*(\\d{1,4})\\b");

    /** A contiguous page range that (probably) holds one invoice. */
    public record Segment(int fromPage, int toPage, String text) {}

    public List<Segment> segment(List<ParsedPage> pages) {
        List<ParsedPage> nonBlank = pages.stream().filter(p -> !p.isBlank()).toList();
        if (nonBlank.isEmpty()) {
            return List.of();
        }

        boolean anyMarker = nonBlank.stream()
                .anyMatch(p -> pageIndex(p.text()).isPresent() || invoiceNumber(p.text()).isPresent());
        if (!anyMarker) {
            return nonBlank.size() <= 3 ? List.of(merge(nonBlank)) : nonBlank.stream().map(p -> merge(List.of(p))).toList();
        }

        List<Segment> segments = new ArrayList<>();
        List<ParsedPage> current = new ArrayList<>();
        String currentNumber = null;
        boolean currentComplete = false; // last page said "Page N of N"

        for (ParsedPage page : nonBlank) {
            Optional<int[]> pageOf = pageOf(page.text());
            Optional<String> number = invoiceNumber(page.text());

            boolean startNew;
            if (pageOf.isPresent()) {
                startNew = pageOf.get()[0] == 1;
            } else if (number.isPresent()) {
                startNew = currentNumber != null && !currentNumber.equals(number.get());
            } else {
                startNew = currentComplete;
            }
            if (current.size() >= MAX_PAGES_PER_SEGMENT) {
                startNew = true;
            }

            if (startNew && !current.isEmpty()) {
                segments.add(merge(current));
                current = new ArrayList<>();
                currentNumber = null;
            }
            current.add(page);
            if (currentNumber == null && number.isPresent()) {
                currentNumber = number.get();
            }
            currentComplete = pageOf.isPresent() && pageOf.get()[0] >= pageOf.get()[1];
        }
        if (!current.isEmpty()) {
            segments.add(merge(current));
        }
        return segments;
    }

    /** Normalised invoice number found on the page, if any. */
    static Optional<String> invoiceNumber(String text) {
        Matcher m = INVOICE_NUMBER.matcher(text);
        return m.find() ? Optional.of(m.group(1).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "")) : Optional.empty();
    }

    /** k from "Page k of N", if present. */
    static Optional<Integer> pageIndex(String text) {
        return pageOf(text).map(kn -> kn[0]);
    }

    /** {k, N} from "Page k of N", if present. */
    static Optional<int[]> pageOf(String text) {
        Matcher m = PAGE_X_OF_Y.matcher(text);
        return m.find() ? Optional.of(new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))}) : Optional.empty();
    }

    private static Segment merge(List<ParsedPage> pages) {
        StringBuilder sb = new StringBuilder();
        for (ParsedPage p : pages) {
            sb.append("--- Page ").append(p.pageNumber()).append(" ---\n").append(p.text().strip()).append("\n\n");
        }
        return new Segment(pages.getFirst().pageNumber(), pages.getLast().pageNumber(), sb.toString());
    }
}
