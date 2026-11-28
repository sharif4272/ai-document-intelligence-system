package com.docintel.ingestion;

import java.awt.image.BufferedImage;

/**
 * Abstraction over the OCR engine, so the engine can be swapped (Tesseract today,
 * a cloud OCR or PaddleOCR service later) and mocked in unit tests.
 */
public interface OcrEngine {

    /**
     * @return recognised text (lines separated by '\n') and mean confidence 0..100
     */
    OcrResult recognize(BufferedImage image);

    record OcrResult(String text, double confidence) {

        public static final OcrResult EMPTY = new OcrResult("", 0);
    }
}
