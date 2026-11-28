package com.docintel.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Money / date / text normalisation used everywhere in extraction and validation. */
class ParsersTest {

    @ParameterizedTest(name = "\"{0}\" -> {1}")
    @CsvSource(delimiter = ';', value = {
            "1,234.56; 1234.56",
            "1.234,56; 1234.56",
            "$ 1 234.56; 1234.56",
            "(150.00); -150.00",
            "BDT 12,500; 12500",
            "12,5; 12.5",
            "1.234.567; 1234567",
            "€1.234.567,89; 1234567.89",
            "USD 1,000.00-; -1000.00"
    })
    void parsesMoneyFormats(String raw, String expected) {
        assertThat(MoneyParser.parse(raw)).isEqualByComparingTo(new BigDecimal(expected));
    }

    @Test
    void invalidMoneyIsNull() {
        assertThat(MoneyParser.parse("abc")).isNull();
        assertThat(MoneyParser.parse("")).isNull();
        assertThat(MoneyParser.parse(null)).isNull();
    }

    @ParameterizedTest(name = "\"{0}\" -> {1}")
    @CsvSource(delimiter = ';', value = {
            "2024-03-15; 2024-03-15",
            "15 Mar 2024; 2024-03-15",
            "March 15, 2024; 2024-03-15",
            "03/15/2024; 2024-03-15",
            "15/03/2024; 2024-03-15",
            "15.03.2024; 2024-03-15",
            "1st Jan 2024; 2024-01-01",
            "15-Mar-24; 2024-03-15"
    })
    void parsesDateFormats(String raw, String expected) {
        assertThat(DateParser.parse(raw)).contains(LocalDate.parse(expected));
    }

    @Test
    void rejectsImpossibleDates() {
        assertThat(DateParser.parse("31/02/2024")).isEmpty();
        assertThat(DateParser.parse("not a date")).isEmpty();
    }

    @Test
    void normalisesForComparison() {
        assertThat(TextNormalizer.invoiceNumber("inv-2024/001 ")).isEqualTo("INV2024001");
        assertThat(TextNormalizer.company("ACME Trading Co., Ltd.")).isEqualTo("acme trading");
    }
}
