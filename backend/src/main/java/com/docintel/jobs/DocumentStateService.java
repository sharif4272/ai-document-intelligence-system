package com.docintel.jobs;

import com.docintel.common.NotFoundException;
import com.docintel.document.Document;
import com.docintel.document.DocumentRepository;
import com.docintel.document.DocumentStatus;
import com.docintel.invoice.InvoiceRepository;
import com.docintel.invoice.InvoiceStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * All document status changes in one place, each in its own short transaction, plus the processing
 * history (timeline) shown in the UI. Keeping transactions short matters because the pipeline itself
 * can run for minutes on a large PDF.
 */
@Service
public class DocumentStateService {

    private final DocumentRepository documents;
    private final InvoiceRepository invoices;
    private final ProcessingEventRepository events;

    public DocumentStateService(DocumentRepository documents, InvoiceRepository invoices,
                                ProcessingEventRepository events) {
        this.documents = documents;
        this.invoices = invoices;
        this.events = events;
    }

    @Transactional
    public Document markQueued(UUID id) {
        Document doc = load(id);
        doc.setStatus(DocumentStatus.QUEUED);
        doc.setStage("QUEUED");
        doc.setProgress(0);
        doc.setErrorMessage(null);
        return doc;
    }

    @Transactional
    public Document markProcessing(UUID id, int attempt) {
        Document doc = load(id);
        doc.setStatus(DocumentStatus.PROCESSING);
        doc.setStage("PARSING");
        doc.setProgress(2);
        doc.setErrorMessage(null);
        log(id, "PARSING", "INFO", "Processing started (attempt " + attempt + ")", null);
        return doc;
    }

    public void progress(UUID id, String stage, int percent) {
        documents.updateProgress(id, stage, Math.max(0, Math.min(100, percent)), Instant.now());
    }

    @Transactional
    public void markCompleted(UUID id, int pageCount) {
        Document doc = load(id);
        doc.setStatus(DocumentStatus.COMPLETED);
        doc.setStage("COMPLETED");
        doc.setProgress(100);
        doc.setPageCount(pageCount);
        doc.setProcessedAt(Instant.now());
        refreshCounts(doc);
    }

    /** Called after manual corrections / approvals so list views show the right "needs review" count. */
    @Transactional
    public void refreshCounts(UUID id) {
        refreshCounts(load(id));
    }

    @Transactional
    public void markRetrying(UUID id, String error, int attempt, long delayMs) {
        Document doc = load(id);
        doc.setStatus(DocumentStatus.QUEUED);
        doc.setStage("RETRY_SCHEDULED");
        doc.setErrorMessage(error);
        log(id, "RETRY", "WARN", "Attempt " + attempt + " failed: " + error + " – retrying in "
                + Math.round(delayMs / 1000.0) + " s", null);
    }

    @Transactional
    public void markFailed(UUID id, String error) {
        Document doc = load(id);
        doc.setStatus(DocumentStatus.FAILED);
        doc.setStage("FAILED");
        doc.setErrorMessage(error);
        log(id, "FAILED", "ERROR", error, null);
    }

    public void log(UUID documentId, String stage, String level, String message, Long durationMs) {
        events.save(new ProcessingEvent(documentId, stage, level, message, durationMs));
    }

    private void refreshCounts(Document doc) {
        doc.setInvoiceCount((int) invoices.countByDocumentId(doc.getId()));
        doc.setReviewCount((int) invoices.countByDocumentIdAndStatus(doc.getId(), InvoiceStatus.NEEDS_REVIEW));
    }

    private Document load(UUID id) {
        return documents.findById(id).orElseThrow(() -> new NotFoundException("Document " + id + " not found"));
    }
}
