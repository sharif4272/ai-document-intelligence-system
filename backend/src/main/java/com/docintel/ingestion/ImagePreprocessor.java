package com.docintel.ingestion;

import org.springframework.stereotype.Component;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;

/**
 * Improves poor-quality scans and photos before OCR (pure Java, no native libraries).
 *
 * <p>Two strategies are offered; the OCR service tries the second only when the first gives
 * low confidence:
 * <ol>
 *   <li>{@link #prepareGray}: grayscale → upscale small images → contrast stretch
 *       (good for most scans, keeps anti-aliasing information)</li>
 *   <li>{@link #binarize}: Otsu black/white threshold
 *       (helps with faded text, coloured backgrounds, shadows from phone photos)</li>
 * </ol>
 */
@Component
public class ImagePreprocessor {

    /** Tesseract works best when text is ~20-40 px high; small images are scaled up to this width. */
    private static final int MIN_WIDTH = 1800;
    private static final int MAX_SCALE = 3;

    public BufferedImage prepareGray(BufferedImage source) {
        BufferedImage gray = toGray(source);
        gray = upscaleIfSmall(gray);
        return stretchContrast(gray);
    }

    /** Converts any image (RGB, CMYK-converted, indexed, ...) to 8-bit grayscale on a white background. */
    BufferedImage toGray(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_BYTE_GRAY) {
            return source;
        }
        BufferedImage gray = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = gray.createGraphics();
        try {
            g.setColor(java.awt.Color.WHITE);                 // transparent PNG areas become white, not black
            g.fillRect(0, 0, gray.getWidth(), gray.getHeight());
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        return gray;
    }

    BufferedImage upscaleIfSmall(BufferedImage gray) {
        if (gray.getWidth() >= MIN_WIDTH) {
            return gray;
        }
        double scale = Math.min(MAX_SCALE, (double) MIN_WIDTH / gray.getWidth());
        int w = (int) Math.round(gray.getWidth() * scale);
        int h = (int) Math.round(gray.getHeight() * scale);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(gray, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** Maps the 1st..99th brightness percentile to 0..255, which rescues washed-out or dark scans. */
    BufferedImage stretchContrast(BufferedImage gray) {
        int[] histogram = histogram(gray);
        long total = (long) gray.getWidth() * gray.getHeight();
        int low = percentile(histogram, total, 0.01);
        int high = percentile(histogram, total, 0.99);
        if (high - low < 10) {
            return gray; // (almost) uniform image – nothing to stretch
        }
        int[] lut = new int[256];
        for (int v = 0; v < 256; v++) {
            int mapped = (v - low) * 255 / (high - low);
            lut[v] = Math.max(0, Math.min(255, mapped));
        }
        return applyLut(gray, lut);
    }

    /** Otsu's method: picks the threshold that best separates ink from paper. */
    public BufferedImage binarize(BufferedImage gray) {
        gray = toGray(gray);
        int[] histogram = histogram(gray);
        long total = (long) gray.getWidth() * gray.getHeight();
        int threshold = otsuThreshold(histogram, total);
        int[] lut = new int[256];
        for (int v = 0; v < 256; v++) {
            lut[v] = v > threshold ? 255 : 0;
        }
        return applyLut(gray, lut);
    }

    static int otsuThreshold(int[] histogram, long total) {
        double sumAll = 0;
        for (int i = 0; i < 256; i++) {
            sumAll += (double) i * histogram[i];
        }
        double sumBackground = 0;
        long weightBackground = 0;
        double bestVariance = -1;
        int best = 127;
        for (int t = 0; t < 256; t++) {
            weightBackground += histogram[t];
            if (weightBackground == 0) {
                continue;
            }
            long weightForeground = total - weightBackground;
            if (weightForeground == 0) {
                break;
            }
            sumBackground += (double) t * histogram[t];
            double meanBackground = sumBackground / weightBackground;
            double meanForeground = (sumAll - sumBackground) / weightForeground;
            double diff = meanBackground - meanForeground;
            double betweenVariance = (double) weightBackground * weightForeground * diff * diff;
            if (betweenVariance > bestVariance) {
                bestVariance = betweenVariance;
                best = t;
            }
        }
        return best;
    }

    private static int[] histogram(BufferedImage gray) {
        int[] histogram = new int[256];
        Raster raster = gray.getRaster();
        int w = gray.getWidth();
        int[] row = new int[w];
        for (int y = 0; y < gray.getHeight(); y++) {
            raster.getSamples(0, y, w, 1, 0, row);
            for (int v : row) {
                histogram[v & 0xFF]++;
            }
        }
        return histogram;
    }

    private static int percentile(int[] histogram, long total, double fraction) {
        long target = (long) (total * fraction);
        long cumulative = 0;
        for (int v = 0; v < 256; v++) {
            cumulative += histogram[v];
            if (cumulative > target) {
                return v;
            }
        }
        return 255;
    }

    private static BufferedImage applyLut(BufferedImage gray, int[] lut) {
        BufferedImage out = new BufferedImage(gray.getWidth(), gray.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
        Raster in = gray.getRaster();
        WritableRaster dst = out.getRaster();
        int w = gray.getWidth();
        int[] row = new int[w];
        for (int y = 0; y < gray.getHeight(); y++) {
            in.getSamples(0, y, w, 1, 0, row);
            for (int x = 0; x < w; x++) {
                row[x] = lut[row[x] & 0xFF];
            }
            dst.setSamples(0, y, w, 1, 0, row);
        }
        return out;
    }
}
