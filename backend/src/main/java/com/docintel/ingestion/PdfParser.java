package com.docintel.ingestion;

import com.docintel.common.ProcessingException;
import com.docintel.config.AppProperties;
import com.docintel.document.FileType;
import com.docintel.document.PageSource;
import com.docintel.ingestion.OcrEngine.OcrResult;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reads PDFs page by page – digital and scanned pages in the same file are both supported.
 *
 * <p>For every page:
 * <ul>
 *   <li>if the page has an embedded text layer → use it (fast, exact)</li>
 *   <li>otherwise (scanned page) → render it to a 300-DPI grayscale image and OCR it</li>
 * </ul>
 *
 * <p>Large files (≈1000 pages): the PDF is read from disk (not loaded fully into memory), OCR runs on
 * a fixed-size thread pool, and a semaphore limits how many rendered page images exist at once,
 * so memory stays bounded no matter how many pages the file has.
 */
@Component
public class PdfParser {

    private static final Logger log = LoggerFactory.getLogger(PdfParser.class);

    private final OcrService ocrService;
    private final AppProperties.Ocr config;

    public PdfParser(OcrService ocrService, AppProperties props) {
        this.ocrService = ocrService;
        this.config = props.ocr();
    }

    public ParsedDocument parse(File file, ProgressListener progress) {
        List<String> warnings = Collections.synchronizedList(new ArrayList<>());

        try (PDDocument pdf = Loader.loadPDF(file)) {
            int pageCount = pdf.getNumberOfPages();
            if (pageCount == 0) {
                throw ProcessingException.permanent("PDF has no pages");
            }

            ParsedPage[] pages = new ParsedPage[pageCount];
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true); // reading order that matches the visual layout
            PDFRenderer renderer = new PDFRenderer(pdf);

            AtomicInteger done = new AtomicInteger();
            Semaphore inFlight = new Semaphore(config.maxParallel() * 2); // max rendered images in memory
            List<CompletableFuture<Void>> ocrTasks = new ArrayList<>();

            try (ExecutorService ocrPool = Executors.newFixedThreadPool(config.maxParallel())) {
                for (int i = 0; i < pageCount; i++) {
                    final int pageNumber = i + 1;
                    String text = extractText(stripper, pdf, pageNumber, warnings);

                    if (text.strip().length() >= config.minTextChars()) {
                        // Digital page: text layer is good enough.
                        pages[i] = new ParsedPage(pageNumber, text, PageSource.TEXT_LAYER, null);
                        progress.onProgress(done.incrementAndGet(), pageCount);
                        continue;
                    }

                    // Scanned page: render (PDFBox is single-threaded, so rendering stays on this thread)...
                    BufferedImage image = render(renderer, i, warnings);
                    if (image == null) {
                        pages[i] = new ParsedPage(pageNumber, "", PageSource.OCR, 0.0);
                        progress.onProgress(done.incrementAndGet(), pageCount);
                        continue;
                    }
                    inFlight.acquireUninterruptibly();
                    final int index = i;
                    // ...and OCR in parallel on the pool.
                    ocrTasks.add(CompletableFuture.runAsync(() -> {
                        try {
                            OcrResult result = ocrService.recognize(image);
                            pages[index] = new ParsedPage(pageNumber, result.text(), PageSource.OCR, result.confidence());
                        } catch (ProcessingException e) {
                            if (e.getMessage() != null && e.getMessage().startsWith("OCR is not configured")) {
                                throw e; // configuration problem: fail the whole document with a clear message
                            }
                            warnings.add("Page " + pageNumber + ": OCR failed (" + e.getMessage() + ")");
                            pages[index] = new ParsedPage(pageNumber, "", PageSource.OCR, 0.0);
                        } finally {
                            inFlight.release();
                            progress.onProgress(done.incrementAndGet(), pageCount);
                        }
                    }, ocrPool));
                }
                // Wait for all OCR work; rethrow configuration errors.
                CompletableFuture.allOf(ocrTasks.toArray(CompletableFuture[]::new)).join();
            } catch (java.util.concurrent.CompletionException e) {
                if (e.getCause() instanceof ProcessingException pe) {
                    throw pe;
                }
                throw ProcessingException.permanent("OCR failed: " + e.getCause(), e);
            }

            return new ParsedDocument(FileType.PDF, List.of(pages), List.of(), List.copyOf(warnings));

        } catch (InvalidPasswordException e) {
            throw ProcessingException.permanent("PDF is password-protected and cannot be read", e);
        } catch (IOException e) {
            throw ProcessingException.permanent("PDF is corrupted or unreadable: " + e.getMessage(), e);
        }
    }

    /** A single broken page must not fail a 1000-page file: log it and continue with empty text. */
    private static String extractText(PDFTextStripper stripper, PDDocument pdf, int pageNumber, List<String> warnings) {
        try {
            stripper.setStartPage(pageNumber);
            stripper.setEndPage(pageNumber);
            return stripper.getText(pdf);
        } catch (Exception e) {
            log.debug("Text extraction failed on page {}", pageNumber, e);
            warnings.add("Page " + pageNumber + ": text layer unreadable, falling back to OCR");
            return "";
        }
    }

    private BufferedImage render(PDFRenderer renderer, int pageIndex, List<String> warnings) {
        try {
            return renderer.renderImageWithDPI(pageIndex, config.dpi(), ImageType.GRAY);
        } catch (Exception | OutOfMemoryError e) {
            warnings.add("Page " + (pageIndex + 1) + ": could not be rendered for OCR (" + e.getMessage() + ")");
            return null;
        }
    }
}
