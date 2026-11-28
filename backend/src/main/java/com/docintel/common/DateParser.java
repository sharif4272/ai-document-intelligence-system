package com.docintel.common;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Parses the date formats commonly found on invoices into {@link LocalDate}.
 * STRICT resolving rejects impossible dates such as 31/02/2024.
 *
 * <p>Ambiguity note: "03/04/2024" is tried as US (MM/dd) first, then as dd/MM. The LLM path asks the
 * model for ISO dates directly and lowers confidence when the order is ambiguous.
 */
public final class DateParser {

    private static final List<DateTimeFormatter> FORMATS = List.of(
            "uuuu-MM-dd", "uuuu/MM/dd", "uuuu.MM.dd",
            "d MMM uuuu", "d MMMM uuuu", "d-MMM-uuuu", "d-MMM-uu", "dd MMM, uuuu",
            "MMM d, uuuu", "MMMM d, uuuu", "MMM d uuuu", "MMMM d uuuu",
            "M/d/uuuu", "d/M/uuuu", "d.M.uuuu", "d-M-uuuu", "M/d/uu", "d/M/uu"
    ).stream().map(DateParser::formatter).toList();

    private DateParser() {
    }

    public static Optional<LocalDate> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        // Remove ordinal suffixes ("1st", "22nd") and normalise whitespace.
        String s = raw.strip().replaceAll("(?i)(\\d)(st|nd|rd|th)\\b", "$1").replaceAll("\\s+", " ");
        for (DateTimeFormatter f : FORMATS) {
            try {
                return Optional.of(LocalDate.parse(s, f));
            } catch (DateTimeParseException ignored) {
                // try next format
            }
        }
        return Optional.empty();
    }

    private static DateTimeFormatter formatter(String pattern) {
        return new DateTimeFormatterBuilder()
                .parseCaseInsensitive()
                .appendPattern(pattern)
                .toFormatter(Locale.ENGLISH)
                .withResolverStyle(ResolverStyle.STRICT);
    }
}
