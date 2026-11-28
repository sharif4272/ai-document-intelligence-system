package com.docintel.invoice;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Audit trail entry: who changed which field from what to what (table {@code corrections}). */
@Entity
@Table(name = "corrections")
public class Correction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private UUID invoiceId;

    @Column(nullable = false)
    private String field;

    private String oldValue;
    private String newValue;
    private String correctedBy;
    private Instant createdAt;

    protected Correction() {
        // required by JPA
    }

    public Correction(UUID invoiceId, String field, String oldValue, String newValue, String correctedBy) {
        this.invoiceId = invoiceId;
        this.field = field;
        this.oldValue = oldValue;
        this.newValue = newValue;
        this.correctedBy = correctedBy;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public UUID getInvoiceId() { return invoiceId; }
    public String getField() { return field; }
    public String getOldValue() { return oldValue; }
    public String getNewValue() { return newValue; }
    public String getCorrectedBy() { return correctedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
