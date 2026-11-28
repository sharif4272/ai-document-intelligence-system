package com.docintel.ingestion;

import com.docintel.TestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real Tesseract OCR on a generated "scan". Runs only when tessdata/eng.traineddata exists,
 * so the build does not fail on machines without the OCR model.
 */
@EnabledIf("tessdataAvailable")
class OcrIntegrationTest {

    static boolean tessdataAvailable() {
        return Files.exists(Path.of("tessdata", "eng.traineddata"));
    }

    @Test
    void readsTextFromNoisyLowContrastImage() {
        BufferedImage image = new BufferedImage(1200, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(200, 200, 190));                 // greyish "paper"
        g.fillRect(0, 0, 1200, 300);
        g.setColor(new Color(90, 90, 90));                    // faded ink
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 40));
        g.drawString("INVOICE No: INV-4471", 40, 100);
        g.drawString("Total: 1,250.00 USD", 40, 200);
        g.dispose();

        OcrService ocr = new OcrService(new TesseractOcrEngine(TestSupport.props()), new ImagePreprocessor(),
                TestSupport.props());
        OcrEngine.OcrResult result = ocr.recognize(image);

        assertThat(result.text()).contains("INV-4471").contains("1,250.00");
        assertThat(result.confidence()).isGreaterThan(50);
    }
}
