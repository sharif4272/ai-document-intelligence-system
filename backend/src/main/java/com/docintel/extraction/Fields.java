package com.docintel.extraction;

import java.util.List;

/** Canonical field names, used in the LLM schema, the API, validation issues and corrections. */
public final class Fields {

    public static final String INVOICE_NUMBER = "invoice_number";
    public static final String INVOICE_DATE = "invoice_date";
    public static final String SUPPLIER_NAME = "supplier_name";
    public static final String CUSTOMER_NAME = "customer_name";
    public static final String CURRENCY = "currency";
    public static final String SUBTOTAL = "subtotal";
    public static final String TAX = "tax";
    public static final String TOTAL = "total";
    public static final String LINE_ITEMS = "line_items";

    public static final List<String> HEADER_FIELDS = List.of(
            INVOICE_NUMBER, INVOICE_DATE, SUPPLIER_NAME, CUSTOMER_NAME, CURRENCY, SUBTOTAL, TAX, TOTAL);

    public static final List<String> STRING_FIELDS = List.of(
            INVOICE_NUMBER, INVOICE_DATE, SUPPLIER_NAME, CUSTOMER_NAME, CURRENCY);

    public static final List<String> AMOUNT_FIELDS = List.of(SUBTOTAL, TAX, TOTAL);

    private Fields() {
    }
}
