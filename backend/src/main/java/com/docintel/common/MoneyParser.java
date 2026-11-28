package com.docintel.common;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * Parses money amounts written in many styles into {@link BigDecimal} (never double – no rounding errors).
 *
 * <pre>
 *   "1,234.56"   → 1234.56      (US / UK)
 *   "1.234,56"   → 1234.56      (European)
 *   "$ 1 234.56" → 1234.56      (spaces as thousands separators)
 *   "(150.00)"   → -150.00      (accounting negative)
 *   "BDT 12,500" → 12500
 *   "abc"        → null
 * </pre>
 */
public final class MoneyParser {

    private static final Pattern US_THOUSANDS = Pattern.compile("\\d{1,3}(,\\d{3})+");
    private static final Pattern EU_THOUSANDS = Pattern.compile("\\d{1,3}(\\.\\d{3}){2,}");

    private MoneyParser() {
    }

    public static BigDecimal parse(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.strip();
        if (s.isEmpty()) {
            return null;
        }

        boolean negative = (s.startsWith("(") && s.endsWith(")")) || s.startsWith("-") || s.endsWith("-")
                || s.matches("^[^\\d]*-.*");
        // Keep only digits and separators; drops currency symbols, codes, spaces and apostrophes (1'234.50).
        s = s.replaceAll("[^0-9.,]", "");
        if (s.isEmpty() || !s.matches(".*\\d.*")) {
            return null;
        }

        int lastComma = s.lastIndexOf(',');
        int lastDot = s.lastIndexOf('.');
        if (lastComma >= 0 && lastDot >= 0) {
            // Both present: whichever comes last is the decimal separator.
            if (lastComma > lastDot) {
                s = s.replace(".", "").replace(',', '.');
            } else {
                s = s.replace(",", "");
            }
        } else if (lastComma >= 0) {
            if (US_THOUSANDS.matcher(s).matches()) {
                s = s.replace(",", "");                         // 1,234,567
            } else if (s.indexOf(',') == lastComma && s.length() - lastComma - 1 <= 2) {
                s = s.replace(',', '.');                        // 12,5 or 12,50 (decimal comma)
            } else {
                s = s.replace(",", "");
            }
        } else if (lastDot >= 0 && EU_THOUSANDS.matcher(s).matches()) {
            s = s.replace(".", "");                             // 1.234.567
        }

        try {
            BigDecimal value = new BigDecimal(s);
            return negative ? value.negate() : value;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
