package com.docintel.ingestion;

import com.docintel.document.FileType;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;

/**
 * Detects the real file type from its first bytes ("magic numbers").
 *
 * <p>Security: trusting only the file extension would let someone upload e.g. an executable
 * renamed to {@code invoice.pdf}. We therefore require the content signature to match.
 * CSV has no signature, so it is accepted only with a .csv extension and text-like content.
 */
@Component
public class FileTypeDetector {

    /**
     * @param header   the first bytes of the file (at least 8 recommended)
     * @param filename original filename, used to tell XLSX from other ZIP files and to accept CSV
     * @return detected type, or empty when the file is not supported
     */
    public Optional<FileType> detect(byte[] header, String filename) {
        String ext = extension(filename);

        if (startsWith(header, 0x25, 0x50, 0x44, 0x46)) {                 // %PDF
            return Optional.of(FileType.PDF);
        }
        if (startsWith(header, 0x89, 0x50, 0x4E, 0x47)) {                 // \x89PNG
            return Optional.of(FileType.PNG);
        }
        if (startsWith(header, 0xFF, 0xD8, 0xFF)) {                       // JPEG SOI marker
            return Optional.of(FileType.JPG);
        }
        if (startsWith(header, 0x49, 0x49, 0x2A, 0x00)                    // TIFF little-endian "II*\0"
                || startsWith(header, 0x4D, 0x4D, 0x00, 0x2A)) {          // TIFF big-endian   "MM\0*"
            return Optional.of(FileType.TIFF);
        }
        if (startsWith(header, 0x50, 0x4B, 0x03, 0x04) && ext.equals("xlsx")) {   // ZIP container (OOXML)
            return Optional.of(FileType.XLSX);
        }
        if (startsWith(header, 0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1) // OLE2 (legacy Office)
                && ext.equals("xls")) {
            return Optional.of(FileType.XLS);
        }
        if (ext.equals("csv") && looksLikeText(header)) {
            return Optional.of(FileType.CSV);
        }
        return Optional.empty();
    }

    static String extension(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean startsWith(byte[] data, int... signature) {
        if (data == null || data.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if ((data[i] & 0xFF) != signature[i]) {
                return false;
            }
        }
        return true;
    }

    /** Text files contain no NUL bytes; binary files almost always do within the first bytes. */
    private static boolean looksLikeText(byte[] data) {
        if (data == null) {
            return false;
        }
        for (byte b : data) {
            if (b == 0) {
                return false;
            }
        }
        return true;
    }
}
