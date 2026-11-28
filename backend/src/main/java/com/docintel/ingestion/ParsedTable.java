package com.docintel.ingestion;

import java.util.List;

/**
 * A structured table read from an Excel sheet or CSV file.
 *
 * @param sheetName name of the sheet ("CSV" for CSV files)
 * @param headers   unique column names (duplicates are suffixed: "Amount", "Amount_2")
 * @param rows      data rows below the header; every row has exactly {@code headers.size()} cells
 */
public record ParsedTable(String sheetName, List<String> headers, List<TableRow> rows) {

    /** One data row; {@code rowNumber} is the 1-based row number in the original file (for evidence). */
    public record TableRow(int rowNumber, List<String> cells) {

        public String cell(int index) {
            return index >= 0 && index < cells.size() ? cells.get(index) : "";
        }
    }

    /**
     * Renders the table as plain text ("a | b | c" lines). Used for full-text search, for the
     * page preview, and as LLM input when the columns cannot be mapped deterministically.
     */
    public String toText(int maxRows) {
        StringBuilder sb = new StringBuilder("Sheet: ").append(sheetName).append('\n');
        sb.append(String.join(" | ", headers)).append('\n');
        rows.stream().limit(maxRows).forEach(r -> sb.append(String.join(" | ", r.cells())).append('\n'));
        if (rows.size() > maxRows) {
            sb.append("... (").append(rows.size() - maxRows).append(" more rows)\n");
        }
        return sb.toString();
    }
}
