package com.docintel.document;

import com.docintel.common.BadRequestException;
import com.docintel.config.AppProperties;
import com.docintel.ingestion.FileTypeDetector;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

/**
 * Saves uploaded files to local disk.
 *
 * <p>Security measures:
 * <ul>
 *   <li>the user's filename is never used as a path (prevents path traversal like "../../x");
 *       files are stored as {@code <random-uuid>.<ext>}</li>
 *   <li>the real type is detected from the content (magic bytes) – renamed executables are rejected</li>
 *   <li>size limit enforced</li>
 * </ul>
 * A SHA-256 hash is computed while copying, used to detect re-uploads of the same file.
 */
@Service
public class StorageService {

    public record StoredFile(Path path, String sha256, long size, FileType type) {}

    private final Path root;
    private final long maxBytes;
    private final FileTypeDetector detector;

    public StorageService(AppProperties props, FileTypeDetector detector) {
        this.root = Path.of(props.storage().directory()).toAbsolutePath().normalize();
        this.maxBytes = props.storage().maxFileSizeBytes();
        this.detector = detector;
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create storage directory " + root, e);
        }
    }

    public StoredFile store(MultipartFile upload) {
        if (upload.isEmpty()) {
            throw new BadRequestException("File '" + upload.getOriginalFilename() + "' is empty");
        }
        if (upload.getSize() > maxBytes) {
            throw new BadRequestException("File '" + upload.getOriginalFilename() + "' exceeds the size limit");
        }

        Path temp = root.resolve("upload-" + UUID.randomUUID() + ".tmp");
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(upload.getInputStream(), sha)) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            String hash = HexFormat.of().formatHex(sha.digest());

            byte[] header = readHeader(temp);
            FileType type = detector.detect(header, upload.getOriginalFilename())
                    .orElseThrow(() -> new BadRequestException("Unsupported or unrecognised file type: '"
                            + upload.getOriginalFilename() + "'. Allowed: PDF, JPG, PNG, TIFF, XLSX, XLS, CSV"));

            Path target = root.resolve(UUID.randomUUID() + "." + type.name().toLowerCase(Locale.ROOT));
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
            return new StoredFile(target, hash, Files.size(target), type);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store upload", e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // SHA-256 is always available in the JDK
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // best effort clean-up
            }
        }
    }

    public void delete(String storedPath) {
        try {
            Path p = Path.of(storedPath).toAbsolutePath().normalize();
            if (p.startsWith(root)) { // never delete anything outside the storage folder
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
            // file already gone – nothing to do
        }
    }

    private static byte[] readHeader(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return in.readNBytes(512);
        }
    }
}
