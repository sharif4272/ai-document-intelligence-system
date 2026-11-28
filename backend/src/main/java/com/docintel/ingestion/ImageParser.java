package com.docintel.ingestion;

import com.docintel.common.ProcessingException;
import com.docintel.document.FileType;
import com.docintel.document.PageSource;
import com.docintel.ingestion.OcrEngine.OcrResult;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * OCRs JPG, PNG and (multi-page) TIFF images.
 * Every frame of a multi-page TIFF (common for fax / scanner output) becomes its own page.
 */
@Component
public class ImageParser {

    /** Protects against "decompression bomb" images that would exhaust memory. */
    private static final long MAX_PIXELS = 100_000_000L;

    private final OcrService ocrService;

    public ImageParser(OcrService ocrService) {
        this.ocrService = ocrService;
    }

    public ParsedDocument parse(File file, FileType type, ProgressListener progress) {
        List<String> warnings = new ArrayList<>();
        List<ParsedPage> pages = null;
        Exception lastError = null;

        try (ImageInputStream input = ImageIO.createImageInputStream(file)) {
            Iterator<ImageReader> readers = input == null ? null : ImageIO.getImageReaders(input);
            if (readers == null || !readers.hasNext()) {
                throw ProcessingException.permanent("Image format not readable or file is corrupted");
            }
            // Several readers may be installed (e.g. the JDK TIFF reader and jai-imageio's). Unusual files that
            // one reader rejects are often fine for another, so every reader gets a chance.
            while (pages == null && readers.hasNext()) {
                ImageReader reader = readers.next();
                try {
                    input.seek(0);
                    pages = readFrames(reader, input, warnings, progress);
                } catch (IOException | RuntimeException e) {
                    if (e instanceof ProcessingException pe) {
                        throw pe; // OCR configuration problems are not reader problems
                    }
                    lastError = e;
                    warnings.clear();
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException e) {
            lastError = e;
        }

        if (pages == null) {
            String reason = lastError == null ? "unknown error" : lastError.getMessage();
            throw ProcessingException.permanent("Image is corrupted or unreadable: " + reason, lastError);
        }
        if (pages.isEmpty()) {
            throw ProcessingException.permanent("Image contains no readable frames");
        }
        return new ParsedDocument(type, pages, List.of(), warnings);
    }

    /** Reads and OCRs every frame (multi-page TIFF: one frame per page). */
    private List<ParsedPage> readFrames(ImageReader reader, ImageInputStream input, List<String> warnings,
                                        ProgressListener progress) throws IOException {
        reader.setInput(input);
        int frames = Math.max(1, reader.getNumImages(true));
        List<ParsedPage> pages = new ArrayList<>();
        for (int i = 0; i < frames; i++) {
            long pixels = (long) reader.getWidth(i) * reader.getHeight(i);
            if (pixels > MAX_PIXELS) {
                warnings.add("Page " + (i + 1) + ": image too large (" + pixels + " px), skipped");
                pages.add(new ParsedPage(i + 1, "", PageSource.OCR, 0.0));
                continue;
            }
            BufferedImage image = reader.read(i);
            OcrResult result = ocrService.recognize(image);
            pages.add(new ParsedPage(i + 1, result.text(), PageSource.OCR, result.confidence()));
            progress.onProgress(i + 1, frames);
        }
        return pages;
    }
}
