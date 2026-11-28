package com.docintel.extraction;

import com.docintel.common.DateParser;
import com.docintel.common.MoneyParser;
import com.docintel.common.TextNormalizer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Anti-hallucination check: verifies that every value the LLM returned actually appears in the source text.
 *
 * <p>LLMs sometimes "helpfully" compute a missing total or complete a partial supplier name. Such values
 * are not in the document, so they are treated as ungrounded: the value is removed (kept only as a
 * suggestion for the reviewer) and the invoice is flagged for manual review.
 */
public class GroundingVerifier {

    /**
     * Number-like tokens: 1,234.56 / 1.234,56 / 1'234.56 / 99 / (45.00).
     * Spaces are deliberately not part of a token, so table cells like "2  10.00  20.00" stay separate.
     */
    private static final Pattern NUMBER = Pattern.compile("\\(?-?\\d[\\d,.']*\\d\\)?|\\d");

    /** Date-like tokens in common formats. */
    private static final Pattern DATE = Pattern.compile(
            "\\b\\d{1,4}[-/.]\\d{1,2}[-/.]\\d{1,4}\\b"
                    + "|\\b\\d{1,2}(?:st|nd|rd|th)?[ -](?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[ ,-]+\\d{2,4}\\b"
                    + "|\\b(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]* \\d{1,2}(?:st|nd|rd|th)?,? \\d{4}\\b",
            Pattern.CASE_INSENSITIVE);

    private final String looseSource;
    private final String alnumSource;
    private final Set<BigDecimal> numbers = new HashSet<>();
    /** Digits only ("2,342.31" → "234231"): tolerates OCR separator mix-ups such as "2.342,31" or "2,342,31". */
    private final Set<String> numberDigits = new HashSet<>();
    private final Set<LocalDate> dates = new HashSet<>();

    public GroundingVerifier(String sourceText) {
        String source = sourceText == null ? "" : sourceText;
        this.looseSource = TextNormalizer.loose(source);
        this.alnumSource = TextNormalizer.alnum(source);

        Matcher n = NUMBER.matcher(source);
        while (n.find()) {
            BigDecimal value = MoneyParser.parse(n.group());
            if (value != null) {
                numbers.add(value.abs().stripTrailingZeros());
            }
            String digits = n.group().replaceAll("\\D", "");
            if (digits.length() >= 3) {
                numberDigits.add(digits);
            }
        }
        Matcher d = DATE.matcher(source);
        while (d.find()) {
            DateParser.parse(d.group()).ifPresent(dates::add);
            // also try day-first for slash dates, because DateParser prefers month-first
            String[] parts = d.group().split("[-/.]");
            if (parts.length == 3) {
                DateParser.parse(parts[1] + "/" + parts[0] + "/" + parts[2]).ifPresent(dates::add);
            }
        }
    }

    /** Text value is grounded when it appears in the source (ignoring case, spacing and punctuation). */
    public boolean isTextGrounded(String value) {
        if (value == null) {
            return true;
        }
        String loose = TextNormalizer.loose(value);
        String alnum = TextNormalizer.alnum(value);
        return looseSource.contains(loose) || (!alnum.isEmpty() && alnumSource.contains(alnum));
    }

    /** Amount is grounded when the same number is printed somewhere in the source. */
    public boolean isNumberGrounded(BigDecimal value) {
        if (value == null || numbers.contains(value.abs().stripTrailingZeros())) {
            return true;
        }
        // Same digits with 2 decimals, only the separators were misread by OCR.
        String digits = value.abs().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace(".", "");
        return digits.length() >= 3 && numberDigits.contains(digits);
    }

    /** Date is grounded when a date in the source resolves to the same calendar day. */
    public boolean isDateGrounded(LocalDate value, String evidence) {
        if (value == null) {
            return true;
        }
        return dates.contains(value) || (evidence != null && isTextGrounded(evidence)
                && DateParser.parse(evidence).map(value::equals).orElse(false));
    }

    /** Currency is grounded when its ISO code, or the evidence snippet (e.g. a "$" sign), is in the source. */
    public boolean isCurrencyGrounded(String code, String evidence) {
        if (code == null) {
            return true;
        }
        return looseSource.contains(code.toLowerCase(Locale.ROOT))
                || (evidence != null && !evidence.isBlank() && isTextGrounded(evidence));
    }
}
