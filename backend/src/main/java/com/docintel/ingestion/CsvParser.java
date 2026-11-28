package com.docintel.ingestion;

import com.docintel.common.ProcessingException;
import com.docintel.document.FileType;
import com.docintel.document.PageSource;
import com.docintel.ingestion.ParsedTable.TableRow;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads CSV files exported from many different tools:
 * <ul>
 *   <li>encoding: UTF-8 (with or without BOM), falling back to Windows-1252 (old Excel exports)</li>
 *   <li>delimiter: auto-detected among comma, semicolon (European Excel), tab and pipe</li>
 *   <li>quoted values, embedded commas and line breaks are handled by Apache Commons CSV</li>
 * </ul>
 */
@Component
public class CsvParser {

    private static final char[] CANDIDATE_DELIMITERS = {',', ';', '\t', '|'};
    private static final int TEXT_PREVIEW_ROWS = 500;

    public ParsedDocument parse(File file, ProgressListener progress) {
        String content;
        try {
            content = decode(Files.readAllBytes(file.toPath()));
        } catch (IOException e) {
            throw ProcessingException.permanent("CSV file could not be read: " + e.getMessage(), e);
        }
        if (content.isBlank()) {
            throw ProcessingException.permanent("CSV file is empty");
        }

        ParsedTable table = parseText(content);
        if (table.headers().isEmpty()) {
            throw ProcessingException.permanent("CSV contains no data");
        }
        progress.onProgress(1, 1);
        ParsedPage page = new ParsedPage(1, table.toText(TEXT_PREVIEW_ROWS), PageSource.SPREADSHEET, null);
        return new ParsedDocument(FileType.CSV, List.of(page), List.of(table), List.of());
    }

    /** Parses already-decoded CSV text into a table. Package-private for unit tests. */
    static ParsedTable parseText(String content) {
        char delimiter = detectDelimiter(content);
        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setDelimiter(delimiter)
                .setIgnoreEmptyLines(true)
                .setTrim(true)
                .build();

        List<TableRow> rows = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(content, format)) {
            int rowNumber = 0;
            for (CSVRecord record : parser) {
                rowNumber++;
                List<String> cells = new ArrayList<>(record.size());
                record.forEach(cells::add);
                rows.add(new TableRow(rowNumber, cells));
            }
        } catch (IOException | RuntimeException e) {
            throw ProcessingException.permanent("CSV is malformed: " + e.getMessage(), e);
        }
        return TableBuilder.build("CSV", rows);
    }

    /** Picks the delimiter that appears most often (outside quotes) in the first lines. */
    static char detectDelimiter(String content) {
        String sample = content.lines().filter(l -> !l.isBlank()).limit(5)
                .reduce("", (a, b) -> a + "\n" + b);
        char best = ',';
        int bestCount = 0;
        for (char candidate : CANDIDATE_DELIMITERS) {
            int count = countOutsideQuotes(sample, candidate);
            if (count > bestCount) {
                best = candidate;
                bestCount = count;
            }
        }
        return best;
    }

    private static int countOutsideQuotes(String text, char c) {
        boolean inQuotes = false;
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '"') {
                inQuotes = !inQuotes;
            } else if (ch == c && !inQuotes) {
                count++;
            }
        }
        return count;
    }

    /** Strict UTF-8 first; if the bytes are not valid UTF-8, assume Windows-1252. */
    static String decode(byte[] bytes) {
        int offset = 0;
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            offset = 3; // UTF-8 byte-order mark written by Excel
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes, offset, bytes.length - offset);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(buffer)
                    .toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, offset, bytes.length - offset, Charset.forName("windows-1252"));
        }
    }
}
