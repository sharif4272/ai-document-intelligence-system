package com.docintel.invoice;

/** ERROR and WARNING send the invoice to manual review; INFO is purely informational. */
public enum Severity {
    ERROR, WARNING, INFO;

    public boolean requiresReview() {
        return this != INFO;
    }
}
