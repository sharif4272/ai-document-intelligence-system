package com.docintel.ingestion;

import com.docintel.document.FileType;

import java.util.List;

/**
 * Output of the ingestion step: everything that could be read from one file.
 *
 * @param fileType detected file type
 * @param pages    text per page / image / sheet (always filled, also for spreadsheets)
 * @param tables   structured tables (only for XLSX, XLS and CSV; empty otherwise)
 * @param warnings non-fatal problems, e.g. "page 17 could not be read" – shown in the processing history
 */
public record ParsedDocument(FileType fileType, List<ParsedPage> pages, List<ParsedTable> tables,
                             List<String> warnings) {

    public boolean hasTables() {
        return tables != null && !tables.isEmpty();
    }
}
