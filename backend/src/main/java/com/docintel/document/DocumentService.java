package com.docintel.document;

import com.docintel.common.BadRequestException;
import com.docintel.common.NotFoundException;
import com.docintel.config.AppProperties;
import com.docintel.jobs.DocumentStateService;
import com.docintel.jobs.JobQueue;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * STEP 1 & 2 of the flow – accepts uploads, stores them and puts a processing job in the queue.
 * The HTTP request returns immediately (202 Accepted); the heavy work runs in the background.
 */
@Service
public class DocumentService {

    /** Outcome per uploaded file – one bad file never fails the whole batch. */
    public record UploadOutcome(UUID documentId, String fileName, DocumentStatus status,
                                boolean duplicate, String error) {}

    private final StorageService storage;
    private final DocumentRepository documents;
    private final JobQueue queue;
    private final DocumentStateService state;
    private final AppProperties.Jobs jobConfig;

    public DocumentService(StorageService storage, DocumentRepository documents, JobQueue queue,
                           DocumentStateService state, AppProperties props) {
        this.storage = storage;
        this.documents = documents;
        this.queue = queue;
        this.state = state;
        this.jobConfig = props.jobs();
    }

    public List<UploadOutcome> upload(List<MultipartFile> files) {
        if (files == null || files.isEmpty()) {
            throw new BadRequestException("No files were uploaded");
        }
        List<UploadOutcome> results = new ArrayList<>();
        for (MultipartFile file : files) {
            String name = file.getOriginalFilename() == null ? "unnamed" : file.getOriginalFilename();
            try {
                results.add(uploadOne(file, name));
            } catch (BadRequestException e) {
                results.add(new UploadOutcome(null, name, null, false, e.getMessage()));
            }
        }
        return results;
    }

    private UploadOutcome uploadOne(MultipartFile file, String name) {
        StorageService.StoredFile stored = storage.store(file);

        // Same bytes uploaded before? Re-use the earlier result instead of paying for OCR/LLM again.
        Optional<Document> existing = documents.findFirstBySha256OrderByCreatedAtAsc(stored.sha256());
        if (existing.isPresent()) {
            storage.delete(stored.path().toString());
            Document d = existing.get();
            return new UploadOutcome(d.getId(), name, d.getStatus(), true, null);
        }

        Document doc = new Document();
        doc.setOriginalFilename(sanitizeName(name));
        doc.setStoredPath(stored.path().toString());
        doc.setContentType(file.getContentType());
        doc.setFileType(stored.type());
        doc.setSizeBytes(stored.size());
        doc.setSha256(stored.sha256());
        doc.setStatus(DocumentStatus.QUEUED);
        doc.setStage("QUEUED");
        doc = documents.save(doc);

        queue.enqueue(doc.getId(), jobConfig.maxAttempts());
        state.log(doc.getId(), "UPLOAD", "INFO", "Uploaded " + stored.type() + " (" + stored.size() + " bytes)", null);
        return new UploadOutcome(doc.getId(), name, DocumentStatus.QUEUED, false, null);
    }

    public Page<Document> list(DocumentStatus status, int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 200),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        return status == null ? documents.findAll(pageable) : documents.findByStatus(status, pageable);
    }

    public Document get(UUID id) {
        return documents.findById(id).orElseThrow(() -> new NotFoundException("Document " + id + " not found"));
    }

    /** Runs the full pipeline again (e.g. after a failure or after improving prompts). */
    public Document reprocess(UUID id) {
        get(id);
        if (queue.hasActiveJob(id)) {
            throw new BadRequestException("Document is already queued or processing");
        }
        Document doc = state.markQueued(id);
        queue.enqueue(id, jobConfig.maxAttempts());
        state.log(id, "REPROCESS", "INFO", "Re-processing requested", null);
        return doc;
    }

    /** Re-queues every FAILED document. */
    public int retryFailed() {
        List<Document> failed = documents.findByStatus(DocumentStatus.FAILED, Pageable.unpaged()).getContent();
        int count = 0;
        for (Document d : failed) {
            if (!queue.hasActiveJob(d.getId())) {
                reprocess(d.getId());
                count++;
            }
        }
        return count;
    }

    @Transactional
    public void delete(UUID id) {
        Document doc = get(id);
        documents.delete(doc); // pages, invoices, jobs, events are removed by ON DELETE CASCADE
        storage.delete(doc.getStoredPath());
    }

    /** Keeps only a safe display name (no folders, no control characters). */
    private static String sanitizeName(String name) {
        String base = name.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1);
        base = base.replaceAll("[\\p{Cntrl}]", "");
        return base.length() > 255 ? base.substring(base.length() - 255) : base;
    }
}
