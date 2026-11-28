package com.docintel.invoice;

/**
 * Review state of an extracted invoice.
 * <ul>
 *   <li>VALIDATED    – all rules passed, no human action needed</li>
 *   <li>NEEDS_REVIEW – at least one ERROR/WARNING issue or low-confidence field</li>
 *   <li>APPROVED     – a reviewer checked (and possibly corrected) the record</li>
 * </ul>
 */
public enum InvoiceStatus {
    VALIDATED, NEEDS_REVIEW, APPROVED
}
