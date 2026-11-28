package com.docintel.invoice;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/** A rule violation or review flag attached to an invoice (table {@code validation_issues}). */
@Entity
@Table(name = "validation_issues")
public class ValidationIssue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invoice_id")
    private Invoice invoice;

    @Column(nullable = false)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Severity severity;

    private String field;

    @Column(nullable = false)
    private String message;

    private Instant createdAt;

    protected ValidationIssue() {
        // required by JPA
    }

    public ValidationIssue(String code, Severity severity, String field, String message) {
        this.code = code;
        this.severity = severity;
        this.field = field;
        this.message = message;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Invoice getInvoice() { return invoice; }
    void setInvoice(Invoice invoice) { this.invoice = invoice; }
    public String getCode() { return code; }
    public Severity getSeverity() { return severity; }
    public String getField() { return field; }
    public String getMessage() { return message; }
    public Instant getCreatedAt() { return createdAt; }
}
