package com.docintel.ingestion;

import com.docintel.document.PageSource;

/**
 * Text of one page (PDF page, image frame or spreadsheet sheet) after ingestion.
 *
 * @param pageNumber    1-based page number
 * @param text          extracted text ("" when nothing could be read)
 * @param source        how the text was obtained
 * @param ocrConfidence average OCR confidence 0..100, or {@code null} when OCR was not used
 */
public record ParsedPage(int pageNumber, String text, PageSource source, Double ocrConfidence) {

    public boolean isBlank() {
        return text == null || text.isBlank();
    }
}
