package com.docintel.jobs;

import com.docintel.common.ProcessingException;
import com.docintel.document.Document;
import com.docintel.document.DocumentPage;
import com.docintel.document.DocumentPageRepository;
import com.docintel.document.PageSource;
import com.docintel.extraction.ExtractedInvoice;
import com.docintel.extraction.LlmInvoiceExtractor;
import com.docintel.extraction.SpreadsheetInvoiceMapper;
import com.docintel.ingestion.IngestionService;
import com.docintel.ingestion.InvoiceSegmenter;
import com.docintel.ingestion.InvoiceSegmenter.Segment;
import com.docintel.ingestion.ParsedDocument;
import com.docintel.ingestion.ParsedPage;
import com.docintel.ingestion.ParsedTable;
import com.docintel.invoice.Invoice;
import com.docintel.invoice.InvoiceFactory;
import com.docintel.invoice.InvoiceRepository;
import com.docintel.invoice.InvoiceStatus;
import com.docintel.search.EmbeddingService;
import com.docintel.validation.ValidationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The complete processing pipeline for ONE document. Called by {@link JobWorker} in the background.
 *
 * <pre>
 *  ① PARSING     file → pages of text (+ tables)            progress  2 → 50 %
 *  ② EXTRACTING  pages/tables → structured invoices          progress 50 → 85 %
 *                  spreadsheets: deterministic column mapping (LLM only as fallback)
 *                  PDFs/images : split into invoices → LLM per invoice (in parallel)
 *  ③ VALIDATING  business rules + duplicate / cross-source check, then save   85 → 92 %
 *  ④ INDEXING    embeddings for semantic search                               92 → 100 %
 * </pre>
 * Each step writes an entry to the processing history so the UI can show a timeline.
 */
@Service
public class DocumentPipeline {

    private static final Logger log = LoggerFactory.getLogger(DocumentPipeline.class);
    private static final int TABLE_TEXT_ROWS_FOR_LLM = 300;

    private final DocumentStateService state;
    private final IngestionService ingestion;
    private final InvoiceSegmenter segmenter;
    private final SpreadsheetInvoiceMapper spreadsheetMapper;
    private final LlmInvoiceExtractor llmExtractor;
    private final ValidationService validation;
    private final EmbeddingService embeddings;
    private final DocumentPageRepository pages;
    private final InvoiceRepository invoices;

    public DocumentPipeline(DocumentStateService state, IngestionService ingestion, InvoiceSegmenter segmenter,
                            SpreadsheetInvoiceMapper spreadsheetMapper, LlmInvoiceExtractor llmExtractor,
                            ValidationService validation, EmbeddingService embeddings,
                            DocumentPageRepository pages, InvoiceRepository invoices) {
        this.state = state;
        this.ingestion = ingestion;
        this.segmenter = segmenter;
        this.spreadsheetMapper = spreadsheetMapper;
        this.llmExtractor = llmExtractor;
        this.validation = validation;
        this.embeddings = embeddings;
        this.pages = pages;
        this.invoices = invoices;
    }

    public void process(UUID documentId, int attempt) {
        long started = System.currentTimeMillis();
        Document doc = state.markProcessing(documentId, attempt);

        // ---------------------------------------------------------------- ① PARSING
        long t = System.currentTimeMillis();
        Progress parseProgress = new Progress(documentId, "PARSING", 2, 50);
        ParsedDocument parsed = ingestion.parse(new File(doc.getStoredPath()), doc.getFileType(), parseProgress::update);
        savePages(documentId, parsed.pages());
        parsed.warnings().forEach(w -> state.log(documentId, "PARSING", "WARN", w, null));
        state.log(documentId, "PARSING", "INFO", describePages(parsed), System.currentTimeMillis() - t);

        // ---------------------------------------------------------------- ② EXTRACTING
        t = System.currentTimeMillis();
        state.progress(documentId, "EXTRACTING", 50);
        List<ExtractedInvoice> extracted = parsed.hasTables()
                ? extractFromTables(documentId, parsed.tables())
                : extractFromPages(documentId, parsed.pages());
        state.log(documentId, "EXTRACTING", "INFO", "Extracted " + extracted.size() + " invoice(s)",
                System.currentTimeMillis() - t);

        // ---------------------------------------------------------------- ③ VALIDATING + SAVE
        t = System.currentTimeMillis();
        state.progress(documentId, "VALIDATING", 85);
        invoices.deleteByDocumentId(documentId); // re-processing replaces earlier results
        List<Invoice> saved = new ArrayList<>();
        int seq = 1;
        for (ExtractedInvoice x : extracted) {
            Invoice invoice = InvoiceFactory.create(documentId, seq++, x);
            validation.validate(invoice);
            saved.add(invoices.save(invoice));
        }
        long review = saved.stream().filter(i -> i.getStatus() == InvoiceStatus.NEEDS_REVIEW).count();
        state.log(documentId, "VALIDATING", review > 0 ? "WARN" : "INFO",
                review + " of " + saved.size() + " invoice(s) need manual review", System.currentTimeMillis() - t);

        // ---------------------------------------------------------------- ④ INDEXING
        t = System.currentTimeMillis();
        state.progress(documentId, "INDEXING", 92);
        if (embeddings.isEnabled()) {
            int failed = 0;
            for (Invoice invoice : saved) {
                try {
                    embeddings.index(invoice);
                } catch (RuntimeException e) {
                    failed++; // search still works by keyword; do not fail the whole document
                    log.warn("Embedding failed for invoice {}", invoice.getId(), e);
                }
            }
            state.log(documentId, "INDEXING", failed > 0 ? "WARN" : "INFO",
                    "Semantic index updated" + (failed > 0 ? " (" + failed + " failed)" : ""),
                    System.currentTimeMillis() - t);
        }

        state.markCompleted(documentId, parsed.pages().size());
        state.log(documentId, "COMPLETED", "INFO", "Processing finished", System.currentTimeMillis() - started);
    }

    // ------------------------------------------------------------------ extraction strategies

    /** Spreadsheets: deterministic mapping per sheet; unknown layouts are sent to the LLM as text. */
    private List<ExtractedInvoice> extractFromTables(UUID documentId, List<ParsedTable> tables) {
        List<ExtractedInvoice> result = new ArrayList<>();
        List<Segment> llmFallback = new ArrayList<>();
        for (int i = 0; i < tables.size(); i++) {
            ParsedTable table = tables.get(i);
            int page = i + 1;
            Optional<List<ExtractedInvoice>> mapped = spreadsheetMapper.map(table, page);
            if (mapped.isPresent()) {
                result.addAll(mapped.get());
                state.log(documentId, "EXTRACTING", "INFO", "Sheet '" + table.sheetName()
                        + "': columns mapped deterministically (" + mapped.get().size() + " invoices)", null);
            } else {
                llmFallback.add(new Segment(page, page, table.toText(TABLE_TEXT_ROWS_FOR_LLM)));
                state.log(documentId, "EXTRACTING", "INFO", "Sheet '" + table.sheetName()
                        + "': layout not recognised, using AI extraction", null);
            }
        }
        result.addAll(runLlm(documentId, llmFallback));
        return result;
    }

    /** PDFs and images: split into invoice segments, then extract every segment with the LLM. */
    private List<ExtractedInvoice> extractFromPages(UUID documentId, List<ParsedPage> parsedPages) {
        List<Segment> segments = segmenter.segment(parsedPages);
        if (segments.isEmpty()) {
            throw ProcessingException.permanent("No readable text found in the document (blank or unreadable scan)");
        }
        state.log(documentId, "EXTRACTING", "INFO", "Detected " + segments.size() + " invoice segment(s)", null);
        return runLlm(documentId, segments);
    }

    /**
     * Runs LLM extraction for all segments in parallel on virtual threads. The LLM client itself limits
     * how many requests are in flight, so a 300-invoice PDF does not hit the API with 300 calls at once.
     */
    private List<ExtractedInvoice> runLlm(UUID documentId, List<Segment> segments) {
        if (segments.isEmpty()) {
            return List.of();
        }
        AtomicInteger done = new AtomicInteger();
        AtomicInteger promptTokens = new AtomicInteger();
        AtomicInteger completionTokens = new AtomicInteger();
        Progress progress = new Progress(documentId, "EXTRACTING", 50, 85);

        List<ExtractedInvoice> result = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<LlmInvoiceExtractor.Result>> futures = new ArrayList<>();
            for (Segment segment : segments) {
                futures.add(pool.submit(() -> {
                    LlmInvoiceExtractor.Result r = llmExtractor.extract(segment);
                    promptTokens.addAndGet(r.promptTokens());
                    completionTokens.addAndGet(r.completionTokens());
                    progress.update(done.incrementAndGet(), segments.size());
                    return r;
                }));
            }
            int skipped = 0;
            for (Future<LlmInvoiceExtractor.Result> f : futures) {
                ExtractedInvoice invoice = f.get().invoice();
                if (invoice == null) {
                    skipped++;
                } else {
                    result.add(invoice);
                }
            }
            if (skipped > 0) {
                state.log(documentId, "EXTRACTING", "INFO", skipped + " segment(s) were not invoices and were skipped", null);
            }
        } catch (ExecutionException e) {
            if (e.getCause() instanceof ProcessingException pe) {
                throw pe;
            }
            throw ProcessingException.transientError("AI extraction failed: " + e.getCause(), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ProcessingException.transientError("Interrupted during AI extraction", e);
        }
        state.log(documentId, "EXTRACTING", "INFO", "LLM token usage: " + promptTokens.get() + " prompt + "
                + completionTokens.get() + " completion", null);
        return result;
    }

    // ------------------------------------------------------------------ helpers

    private void savePages(UUID documentId, List<ParsedPage> parsedPages) {
        pages.deleteByDocumentId(documentId);
        List<DocumentPage> entities = parsedPages.stream()
                .map(p -> new DocumentPage(documentId, p.pageNumber(), sanitize(p.text()), p.source(), p.ocrConfidence()))
                .toList();
        pages.saveAll(entities);
    }

    /** PostgreSQL text columns cannot contain NUL characters, which occasionally appear in PDF text. */
    private static String sanitize(String text) {
        return text == null ? "" : text.replace("\u0000", "");
    }

    private static String describePages(ParsedDocument parsed) {
        long ocr = parsed.pages().stream().filter(p -> p.source() == PageSource.OCR).count();
        double avgConf = parsed.pages().stream().filter(p -> p.ocrConfidence() != null)
                .mapToDouble(ParsedPage::ocrConfidence).average().orElse(Double.NaN);
        String text = "Read " + parsed.pages().size() + " page(s)";
        if (ocr > 0) {
            text += ", " + ocr + " via OCR (avg confidence " + Math.round(avgConf) + " %)";
        }
        if (parsed.hasTables()) {
            text += ", " + parsed.tables().size() + " table(s)";
        }
        return text;
    }

    /** Maps "x of n done" onto a percentage range and writes to the DB only when it changed noticeably. */
    private final class Progress {
        private final UUID documentId;
        private final String stage;
        private final int from;
        private final int to;
        private final AtomicInteger last = new AtomicInteger(-1);

        Progress(UUID documentId, String stage, int from, int to) {
            this.documentId = documentId;
            this.stage = stage;
            this.from = from;
            this.to = to;
        }

        void update(int done, int total) {
            int pct = from + (int) ((to - from) * (done / (double) Math.max(1, total)));
            int previous = last.get();
            if (pct - previous >= 2 && last.compareAndSet(previous, pct)) {
                state.progress(documentId, stage, pct);
            }
        }
    }
}
