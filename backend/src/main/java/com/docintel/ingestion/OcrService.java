package com.docintel.ingestion;

import com.docintel.config.AppProperties;
import com.docintel.ingestion.OcrEngine.OcrResult;
import org.springframework.stereotype.Service;

import java.awt.image.BufferedImage;

/**
 * Runs OCR with an automatic quality fallback:
 * <ol>
 *   <li>OCR the cleaned grayscale image.</li>
 *   <li>If confidence is low (poor scan, photo, faded print), OCR a binarised version too.</li>
 *   <li>Keep whichever result has the higher confidence.</li>
 * </ol>
 */
@Service
public class OcrService {

    private final OcrEngine engine;
    private final ImagePreprocessor preprocessor;
    private final double retryBelowConfidence;

    public OcrService(OcrEngine engine, ImagePreprocessor preprocessor, AppProperties props) {
        this.engine = engine;
        this.preprocessor = preprocessor;
        this.retryBelowConfidence = props.ocr().retryBelowConfidence();
    }

    public OcrResult recognize(BufferedImage raw) {
        BufferedImage gray = preprocessor.prepareGray(raw);
        OcrResult first = engine.recognize(gray);
        if (first.confidence() >= retryBelowConfidence && !first.text().isBlank()) {
            return first;
        }
        OcrResult second = engine.recognize(preprocessor.binarize(gray));
        return second.confidence() > first.confidence() ? second : first;
    }
}
