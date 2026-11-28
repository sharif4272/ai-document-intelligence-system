package com.docintel.ingestion;

import com.docintel.common.ProcessingException;
import com.docintel.config.AppProperties;
import net.sourceforge.tess4j.ITessAPI;
import net.sourceforge.tess4j.Tesseract;
import net.sourceforge.tess4j.Word;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Tesseract OCR via Tess4J. Tess4J ships the native Windows/Linux/macOS libraries,
 * so only the language file ({@code eng.traineddata}) has to be downloaded into the tessdata folder.
 *
 * <p>Thread-safety: a {@link Tesseract} instance is NOT thread-safe, so a new instance is created per
 * call (cheap compared with the recognition itself). Parallelism is limited by the caller.
 */
@Component
public class TesseractOcrEngine implements OcrEngine {

    private static final Logger log = LoggerFactory.getLogger(TesseractOcrEngine.class);

    private final AppProperties.Ocr config;
    private final Path tessdata;

    public TesseractOcrEngine(AppProperties props) {
        this.config = props.ocr();
        this.tessdata = Path.of(config.tessdataPath()).toAbsolutePath().normalize();
        Path model = tessdata.resolve(config.language() + ".traineddata");
        if (!Files.exists(model)) {
            // Not fatal at start-up: digital PDFs and spreadsheets still work without OCR.
            log.warn("OCR language file not found: {} – scanned PDFs and images will fail until it is added", model);
        }
    }

    @Override
    public OcrResult recognize(BufferedImage image) {
        if (!Files.exists(tessdata.resolve(config.language() + ".traineddata"))) {
            throw ProcessingException.permanent("OCR is not configured: missing " + config.language()
                    + ".traineddata in " + tessdata);
        }
        Tesseract tesseract = new Tesseract();
        tesseract.setDatapath(tessdata.toString());
        tesseract.setLanguage(config.language());
        tesseract.setPageSegMode(config.pageSegMode()); // 4 = PSM_SINGLE_COLUMN: table rows stay on one line
        tesseract.setVariable("user_defined_dpi", String.valueOf(config.dpi()));
        tesseract.setVariable("preserve_interword_spaces", "1"); // keeps table columns readable

        try {
            // Text-line level gives us the text AND a confidence per line in a single OCR pass.
            List<Word> lines = tesseract.getWords(image, ITessAPI.TessPageIteratorLevel.RIL_TEXTLINE);
            if (lines == null || lines.isEmpty()) {
                return OcrResult.EMPTY;
            }
            StringBuilder text = new StringBuilder();
            double weightedConfidence = 0;
            int totalChars = 0;
            for (Word line : lines) {
                String lineText = line.getText() == null ? "" : line.getText().strip();
                if (lineText.isEmpty()) {
                    continue;
                }
                text.append(lineText).append('\n');
                weightedConfidence += line.getConfidence() * lineText.length(); // long lines count more
                totalChars += lineText.length();
            }
            double confidence = totalChars == 0 ? 0 : weightedConfidence / totalChars;
            return new OcrResult(text.toString(), confidence);
        } catch (LinkageError e) {
            // UnsatisfiedLinkError etc.: the native Tesseract library could not be loaded on this machine.
            throw ProcessingException.permanent("OCR engine could not be loaded: " + e, e);
        } catch (Exception e) {
            // Native OCR failures are usually caused by the image itself, so retrying will not help.
            throw ProcessingException.permanent("OCR failed: " + e.getMessage(), e);
        }
    }
}
