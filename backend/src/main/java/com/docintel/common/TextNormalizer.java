package com.docintel.common;

import java.util.Locale;

/** Normalisation used to compare values that are written slightly differently in different documents. */
public final class TextNormalizer {

    private TextNormalizer() {
    }

    /** "inv-2024/001 " → "INV2024001". */
    public static String invoiceNumber(String value) {
        if (value == null) {
            return null;
        }
        String n = value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        return n.isEmpty() ? null : n;
    }

    /** "ACME Trading Co., Ltd." → "acme trading" (legal suffixes and punctuation removed). */
    public static String company(String value) {
        if (value == null) {
            return null;
        }
        String n = value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\b(ltd|limited|inc|incorporated|llc|llp|co|company|corp|corporation|plc|pvt|private|gmbh|sa|bv)\\b", " ")
                .replaceAll("\\s+", " ")
                .strip();
        return n.isEmpty() ? null : n;
    }

    /** Lower-case, single spaces – for "is this text contained in that text" checks. */
    public static String loose(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    /** Only letters and digits – survives OCR spacing errors ("INV - 00 1" vs "INV-001"). */
    public static String alnum(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
