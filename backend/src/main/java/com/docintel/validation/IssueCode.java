package com.docintel.validation;

/** All validation rule codes. Shown in the UI and usable as filters. */
public final class IssueCode {

    public static final String MISSING_FIELD = "MISSING_FIELD";
    public static final String INVALID_VALUE = "INVALID_VALUE";
    public static final String NEGATIVE_AMOUNT = "NEGATIVE_AMOUNT";
    public static final String ZERO_TOTAL = "ZERO_TOTAL";
    public static final String LINE_ITEM_MATH = "LINE_ITEM_MATH";
    public static final String LINE_ITEMS_SUM_MISMATCH = "LINE_ITEMS_SUM_MISMATCH";
    public static final String TOTAL_MISMATCH = "TOTAL_MISMATCH";
    public static final String TAX_EXCEEDS_SUBTOTAL = "TAX_EXCEEDS_SUBTOTAL";
    public static final String FUTURE_DATE = "FUTURE_DATE";
    public static final String IMPLAUSIBLE_DATE = "IMPLAUSIBLE_DATE";
    public static final String LOW_CONFIDENCE = "LOW_CONFIDENCE";
    public static final String UNGROUNDED_VALUE = "UNGROUNDED_VALUE";
    public static final String NO_LINE_ITEMS = "NO_LINE_ITEMS";
    public static final String DUPLICATE_INVOICE = "DUPLICATE_INVOICE";
    public static final String CROSS_SOURCE_MISMATCH = "CROSS_SOURCE_MISMATCH";
    public static final String CROSS_SOURCE_VERIFIED = "CROSS_SOURCE_VERIFIED";

    private IssueCode() {
    }
}
