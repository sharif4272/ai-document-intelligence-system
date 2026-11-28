package com.docintel.jobs;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One entry in a document's processing history / timeline (table {@code processing_events}). */
@Entity
@Table(name = "processing_events")
public class ProcessingEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private UUID documentId;

    @Column(nullable = false)
    private String stage;

    /** INFO, WARN or ERROR. */
    @Column(nullable = false)
    private String level;

    @Column(nullable = false, columnDefinition = "text")
    private String message;

    private Long durationMs;
    private Instant createdAt;

    protected ProcessingEvent() {
        // required by JPA
    }

    public ProcessingEvent(UUID documentId, String stage, String level, String message, Long durationMs) {
        this.documentId = documentId;
        this.stage = stage;
        this.level = level;
        this.message = message;
        this.durationMs = durationMs;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public UUID getDocumentId() { return documentId; }
    public String getStage() { return stage; }
    public String getLevel() { return level; }
    public String getMessage() { return message; }
    public Long getDurationMs() { return durationMs; }
    public Instant getCreatedAt() { return createdAt; }
}
