package com.docintel.invoice;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID> {

    List<Invoice> findByDocumentIdOrderBySequenceNoAsc(UUID documentId);

    /**
     * Other invoices with the same normalised invoice number (any supplier).
     * Used for duplicate detection and PDF↔PDF / PDF↔Excel cross-verification.
     */
    @Query("select i from Invoice i where i.invoiceNumberNorm = :numberNorm and i.id <> :excludeId")
    List<Invoice> findSameNumber(String numberNorm, UUID excludeId);

    long countByStatus(InvoiceStatus status);

    long countByDocumentIdAndStatus(UUID documentId, InvoiceStatus status);

    long countByDocumentId(UUID documentId);

    /** Loads line items together with the invoice in one query (avoids N+1 selects). */
    @EntityGraph(attributePaths = "lineItems")
    @Query("select i from Invoice i where i.id = :id")
    Optional<Invoice> findWithLineItems(UUID id);

    @Modifying
    @Transactional
    @Query("delete from Invoice i where i.documentId = :documentId")
    void deleteByDocumentId(UUID documentId);
}
