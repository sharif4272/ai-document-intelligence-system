package com.docintel.validation;

import com.docintel.invoice.Invoice;
import com.docintel.invoice.InvoiceStatus;
import com.docintel.invoice.ValidationIssue;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Runs all validation (business rules + duplicate / cross-source checks), stores the issues on the
 * invoice and decides whether it needs manual review.
 */
@Service
public class ValidationService {

    private final InvoiceValidator validator;
    private final DuplicateChecker duplicateChecker;

    public ValidationService(InvoiceValidator validator, DuplicateChecker duplicateChecker) {
        this.validator = validator;
        this.duplicateChecker = duplicateChecker;
    }

    /**
     * Re-validates the invoice in place. An already APPROVED invoice keeps its status only when
     * no ERROR/WARNING remains; otherwise it goes back to review.
     */
    public void validate(Invoice invoice) {
        List<ValidationIssue> issues = new ArrayList<>(validator.validate(invoice));
        issues.addAll(duplicateChecker.check(invoice));
        invoice.replaceIssues(issues);

        boolean needsReview = issues.stream().anyMatch(i -> i.getSeverity().requiresReview());
        if (needsReview) {
            invoice.setStatus(InvoiceStatus.NEEDS_REVIEW);
        } else if (invoice.getStatus() != InvoiceStatus.APPROVED) {
            invoice.setStatus(InvoiceStatus.VALIDATED);
        }
    }
}
