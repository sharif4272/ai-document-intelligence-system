package com.docintel.document;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Raw text of one page / image / sheet (table {@code document_pages}). */
@Entity
@Table(name = "document_pages")
public class DocumentPage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private UUID documentId;

    private int pageNumber;

    @Column(nullable = false, columnDefinition = "text")
    private String text;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PageSource source;

    private Double ocrConfidence;

    protected DocumentPage() {
        // required by JPA
    }

    public DocumentPage(UUID documentId, int pageNumber, String text, PageSource source, Double ocrConfidence) {
        this.documentId = documentId;
        this.pageNumber = pageNumber;
        this.text = text;
        this.source = source;
        this.ocrConfidence = ocrConfidence;
    }

    public Long getId() { return id; }
    public UUID getDocumentId() { return documentId; }
    public int getPageNumber() { return pageNumber; }
    public String getText() { return text; }
    public PageSource getSource() { return source; }
    public Double getOcrConfidence() { return ocrConfidence; }
}
