package com.docintel.ingestion;

import com.docintel.document.FileType;
import org.springframework.stereotype.Service;

import java.io.File;

/**
 * STEP 3 of the pipeline – turns any supported file into pages of text (and tables for spreadsheets).
 * Simply routes the file to the right parser based on its detected type.
 */
@Service
public class IngestionService {

    private final PdfParser pdfParser;
    private final ImageParser imageParser;
    private final SpreadsheetParser spreadsheetParser;
    private final CsvParser csvParser;

    public IngestionService(PdfParser pdfParser, ImageParser imageParser,
                            SpreadsheetParser spreadsheetParser, CsvParser csvParser) {
        this.pdfParser = pdfParser;
        this.imageParser = imageParser;
        this.spreadsheetParser = spreadsheetParser;
        this.csvParser = csvParser;
    }

    public ParsedDocument parse(File file, FileType type, ProgressListener progress) {
        return switch (type) {
            case PDF -> pdfParser.parse(file, progress);
            case JPG, PNG, TIFF -> imageParser.parse(file, type, progress);
            case XLSX, XLS -> spreadsheetParser.parse(file, type, progress);
            case CSV -> csvParser.parse(file, progress);
        };
    }
}
