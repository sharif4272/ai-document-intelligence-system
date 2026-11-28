package com.docintel.document;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface DocumentRepository extends JpaRepository<Document, UUID> {

    /** Used to detect re-uploads of exactly the same file. */
    Optional<Document> findFirstBySha256OrderByCreatedAtAsc(String sha256);

    Page<Document> findByStatus(DocumentStatus status, Pageable pageable);

    long countByStatus(DocumentStatus status);

    /**
     * Lightweight progress update, executed directly in SQL so the worker does not
     * need to load and re-save the whole entity many times per document.
     */
    @Modifying
    @Transactional
    @Query("update Document d set d.stage = :stage, d.progress = :progress, d.updatedAt = :now where d.id = :id")
    void updateProgress(UUID id, String stage, int progress, Instant now);
}
