package com.docintel.document;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

public interface DocumentPageRepository extends JpaRepository<DocumentPage, Long> {

    List<DocumentPage> findByDocumentIdOrderByPageNumberAsc(UUID documentId);

    /** Removes old pages before a document is re-processed. */
    @Modifying
    @Transactional
    @Query("delete from DocumentPage p where p.documentId = :documentId")
    void deleteByDocumentId(UUID documentId);
}
