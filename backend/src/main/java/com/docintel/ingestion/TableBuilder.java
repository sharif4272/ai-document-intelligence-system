package com.docintel.ingestion;

import com.docintel.ingestion.ParsedTable.TableRow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns raw spreadsheet rows into a {@link ParsedTable}: finds the header row, makes column names
 * unique and drops empty rows. Shared by the Excel and CSV parsers so both behave the same.
 *
 * <p>Real-world sheets often have a title or logo rows above the header ("ACME Ltd – Invoice register"),
 * so the header is the first of the top 15 rows that has at least two non-empty, mostly non-numeric cells.
 */
public final class TableBuilder {

    private static final int HEADER_SEARCH_ROWS = 15;

    private TableBuilder() {
    }

    public static ParsedTable build(String sheetName, List<TableRow> rawRows) {
        List<TableRow> rows = rawRows.stream().filter(r -> !isEmpty(r.cells())).toList();
        if (rows.isEmpty()) {
            return new ParsedTable(sheetName, List.of(), List.of());
        }

        int headerIndex = findHeaderRow(rows);
        List<String> headers = uniqueHeaders(rows.get(headerIndex).cells());

        List<TableRow> data = new ArrayList<>();
        for (int i = headerIndex + 1; i < rows.size(); i++) {
            data.add(new TableRow(rows.get(i).rowNumber(), fitToWidth(rows.get(i).cells(), headers.size())));
        }
        return new ParsedTable(sheetName, headers, data);
    }

    static int findHeaderRow(List<TableRow> rows) {
        for (int i = 0; i < Math.min(HEADER_SEARCH_ROWS, rows.size()); i++) {
            List<String> cells = rows.get(i).cells();
            long filled = cells.stream().filter(c -> !c.isBlank()).count();
            long textual = cells.stream().filter(c -> !c.isBlank() && !looksNumeric(c)).count();
            if (filled >= 2 && textual * 2 >= filled) {
                return i;
            }
        }
        return 0;
    }

    /** "Amount", "Amount" → "Amount", "Amount_2"; blank → "Column_3". */
    static List<String> uniqueHeaders(List<String> raw) {
        Map<String, Integer> seen = new HashMap<>();
        List<String> result = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            String name = raw.get(i).isBlank() ? "Column_" + (i + 1) : raw.get(i).strip();
            int count = seen.merge(name.toLowerCase(), 1, Integer::sum);
            result.add(count == 1 ? name : name + "_" + count);
        }
        return result;
    }

    private static List<String> fitToWidth(List<String> cells, int width) {
        List<String> out = new ArrayList<>(width);
        for (int i = 0; i < width; i++) {
            out.add(i < cells.size() ? cells.get(i) : "");
        }
        return out;
    }

    private static boolean isEmpty(List<String> cells) {
        return cells.stream().allMatch(String::isBlank);
    }

    private static boolean looksNumeric(String s) {
        return s.strip().matches("[-+()$€£৳¥₹.,\\d\\s%]+");
    }
}
